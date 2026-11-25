package com.qidianit.rag.ingest.service;

import com.qidianit.rag.ingest.dto.ChunkDraft;
import com.qidianit.rag.ingest.entity.KbDocument;
import com.qidianit.rag.ingest.vo.ChunkVO;

import java.util.List;

/**
 * 文档索引服务：管线的<b>状态机</b>与<b>分块落库</b>
 *
 * <p>本接口只负责"数据库那半边"，不负责下载、解析、清洗、分块、算向量——
 * 那几步分别由 {@code FileResolver}、读取策略、{@code TextCleaner}、
 * {@code DocumentSpliter}、{@code DocumentEmbeddingClient} 完成。
 * 分开的理由：前几步是"纯计算/IO"，可以单测、可以换实现；状态推进与落库涉及事务和并发，
 * 混在一起就没法单独验证。
 *
 * <p><b>状态机与调用顺序</b>（{@code kb_document.status}）：
 * <pre>
 *   0 待处理    → markParsing     → 1 解析中
 *   1 解析中    → markSplitting   → 2 清洗/分块中
 *   2 清洗/分块 → markVectorizing → 3 向量化中
 *   3 向量化中  → markCompleted   → 4 完成（同事务写 kb_chunk + chunk_count）
 *   任意未终结  → markFailed      → 5 失败（写 error_msg）
 *   5 失败      → resetForRetry   → 0 待处理（人工重试）
 * </pre>
 *
 * <p><b>为什么每一步都要单独落库</b>：管线跑在异步线程里，可能在第 3 步被重启杀掉。
 * 状态停在哪一步，重启后一眼就能看出是"卡在解析"还是"卡在向量化"；
 * 只在开始和结束各写一次的话，进程挂掉时数据库里永远显示"待处理"，
 * 看起来像任务没被领取，实际是执行到一半死了。
 *
 * @author 戴着假发的程序员
 */
public interface DocumentIndexService {

    /**
     * 取待处理的文档实体（管线入口）
     *
     * <p>返回实体而不是 VO，是因为下一步要 {@code filePath} 去 MinIO 取文件。
     * 这里不判断"status 必须是 0"：是否可处理由后续 {@link #markParsing} 的条件更新裁决——
     * 查询与抢占之间永远有窗口，真正的锁只能放在 update 的 where 里。
     *
     * @param docId 文档主键
     * @return 未删除的文档实体
     * @throws com.qidianit.rag.common.exception.BizException 400 参数为空 / 404 不存在或已删除
     */
    KbDocument getIndexableDocument(Long docId);

    /**
     * 开始解析：0 待处理 → 1 解析中（同时清空上一次的失败原因）
     *
     * @param docId 文档主键
     * @throws com.qidianit.rag.common.exception.BizException 409 文档不在待处理状态
     *         （已被其它任务抢占，或已失败待人工重试）——调用方应放弃本次任务，不要重试
     */
    void markParsing(Long docId);

    /**
     * 开始清洗/分块：1 解析中 → 2 清洗/分块中
     *
     * @param docId 文档主键
     * @throws com.qidianit.rag.common.exception.BizException 409 状态已变化
     */
    void markSplitting(Long docId);

    /**
     * 开始向量化：2 清洗/分块中 → 3 向量化中
     *
     * <p>为什么分块与向量化分成两个状态，而不合并成"处理中"：向量化要调外部 embedding
     * 接口（慢、会限流、会超时），分块是纯本地计算（快）。合并成一步的话，
     * 看到文档卡住根本分不清是解析慢还是接口挂了，而这两件事排查方向完全不同。
     *
     * @param docId 文档主键
     * @throws com.qidianit.rag.common.exception.BizException 409 状态已变化
     */
    void markVectorizing(Long docId);

    /**
     * 完成：3 向量化中 → 4 完成，并在<b>同一事务</b>里清掉旧块、写入新块、回填 chunk_count
     *
     * <p>事务边界是这里唯一需要严格保证的东西："删旧块 + 插新块 + 改状态"必须原子。
     * 任何一步失败都要整体回滚，否则会出现"状态=完成、块是旧的"或"块是新的、
     * 状态还在向量化中"这类自相矛盾的数据，而这类数据在页面上看不出问题，
     * 只在检索时表现为答非所问。
     *
     * <p>块序号按入参顺序从 0 重新编号，不信任调用方传的值：序号是"块在文档内的位置"，
     * 只有顺序本身能决定。
     *
     * @param docId  文档主键
     * @param drafts 分块与向量，顺序即块序；<b>不能为空</b>——切出 0 块几乎都是解析出了问题
     *               （扫描版 PDF 全是图片），标成"完成"等于在库里埋一篇永远检索不到的文档
     * @throws com.qidianit.rag.common.exception.BizException 409 状态已变化 / 400 分块为空或缺少向量
     */
    void markCompleted(Long docId, List<ChunkDraft> drafts);

    /**
     * 失败：任意未终结状态 → 5 失败，记录原因（异常版，取类型 + message）
     *
     * <p>不抛异常：调用点本身就在 catch 块里，这里再抛只会把"记录失败"变成新的失败。
     *
     * @param docId 文档主键
     * @param error 抛出的异常
     */
    void markFailed(Long docId, Throwable error);

    /**
     * 失败（非异常场景，如"解析结果为空"这类业务判断）
     *
     * @param docId    文档主键
     * @param errorMsg 失败原因，超长会被截断
     */
    void markFailed(Long docId, String errorMsg);

    /**
     * 人工重试：5 失败 → 0 待处理，清空 error_msg / chunk_count 并删掉残留块
     *
     * @param docId 文档主键
     * @throws com.qidianit.rag.common.exception.BizException 409 当前不是失败态
     */
    void resetForRetry(Long docId);

    /**
     * 分块预览：按 chunk_index 升序返回，不含向量
     *
     * @param docId 文档主键
     * @return 分块列表，文档没有块时返回空列表
     * @throws com.qidianit.rag.common.exception.BizException 404 文档不存在
     */
    List<ChunkVO> listChunks(Long docId);
}
