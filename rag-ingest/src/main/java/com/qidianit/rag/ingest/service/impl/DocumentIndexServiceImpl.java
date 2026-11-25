package com.qidianit.rag.ingest.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.ingest.dto.ChunkDraft;
import com.qidianit.rag.ingest.entity.KbChunk;
import com.qidianit.rag.ingest.entity.KbDocument;
import com.qidianit.rag.ingest.enums.DocStatusEnum;
import com.qidianit.rag.ingest.mapper.KbChunkMapper;
import com.qidianit.rag.ingest.mapper.KbDocumentMapper;
import com.qidianit.rag.ingest.mapper.KbKnowledgeMapper;
import com.qidianit.rag.ingest.service.DocumentIndexService;
import com.qidianit.rag.ingest.vo.ChunkVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 文档索引服务实现：状态机 + 分块落库
 *
 * <p><b>事务边界只有两处，其余方法刻意不加 {@code @Transactional}</b>：
 * <ul>
 *   <li>{@code markCompleted}、{@code resetForRetry}：多条 SQL 必须原子；</li>
 *   <li>其余全是单条 update / select：单条语句本身就在隐式事务里，加注解只会让人
 *       误以为"这里有跨表一致性要求"。更关键的是<b>不能</b>在外面套一个大事务——
 *       状态推进的意义就是"即使后面失败，已推进的状态也要留下"，包进事务恰恰会让它回滚。</li>
 * </ul>
 *
 * <p><b>为什么状态推进用条件更新而不是先查后改</b>："查 status=0 → 改成 1"之间存在窗口，
 * 两个线程会同时通过检查。真正的互斥只能由数据库在一条语句里完成：
 * {@code update ... where status = 0}，返回 0 行即为抢锁失败。这与采集模块用
 * {@code run_status} 当锁是同一套思路。
 *
 * <p><b>为什么这里不 {@code @Async}</b>：{@code @Async} 标在 Service 方法上，
 * 本类内部方法互相调用会因自调用代理失效而静默变同步；而且"哪一步异步"是调度层的决定，
 * 不是持久化层的。异步执行放在管线（提交任务到 {@code indexExecutor}），
 * 本类保持同步、可单测。
 *
 * @author 戴着假发的程序员
 */
@Slf4j
@Service
public class DocumentIndexServiceImpl implements DocumentIndexService {

    /** 状态码一律从枚举取，不在本类写字面量 0/1/2/3 */
    private static final int STATUS_PENDING = DocStatusEnum.PENDING.getCode();

    private static final int STATUS_PARSING = DocStatusEnum.PARSING.getCode();

    private static final int STATUS_SPLITTING = DocStatusEnum.SPLITTING.getCode();

    private static final int STATUS_VECTORIZING = DocStatusEnum.VECTORIZING.getCode();

    /**
     * error_msg 截断长度
     *
     * <p>列是 TEXT 不会截断，但异常堆栈原样存进去能到几十 KB，列表页一查就是几十 MB 负载。
     * 2000 字符足够定位问题，完整堆栈应该去日志里看——数据库不该当日志存储用。
     */
    private static final int MAX_ERROR_LENGTH = 2000;

    /** 新块的默认检索状态：1 参与检索 */
    private static final int ENABLED_YES = 1;

    private final KbDocumentMapper documentMapper;

    private final KbChunkMapper chunkMapper;

    private final KbKnowledgeMapper knowledgeMapper;

    private final ObjectMapper objectMapper;

    public DocumentIndexServiceImpl(KbDocumentMapper documentMapper,
                                    KbChunkMapper chunkMapper,
                                    KbKnowledgeMapper knowledgeMapper,
                                    ObjectMapper objectMapper) {
        this.documentMapper = documentMapper;
        this.chunkMapper = chunkMapper;
        this.knowledgeMapper = knowledgeMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    public KbDocument getIndexableDocument(Long docId) {
        if (docId == null) {
            throw new BizException(400, "文档 id 不能为空");
        }
        KbDocument document = documentMapper.getEntityById(docId);
        if (document == null) {
            throw new BizException(404, "文档不存在或已被删除");
        }
        return document;
    }

    @Override
    public void markParsing(Long docId) {
        advance(docId, STATUS_PENDING, STATUS_PARSING,
                DocStatusEnum.PENDING.getLabel(), DocStatusEnum.PARSING.getLabel());
    }

    @Override
    public void markSplitting(Long docId) {
        advance(docId, STATUS_PARSING, STATUS_SPLITTING,
                DocStatusEnum.PARSING.getLabel(), DocStatusEnum.SPLITTING.getLabel());
    }

    @Override
    public void markVectorizing(Long docId) {
        advance(docId, STATUS_SPLITTING, STATUS_VECTORIZING,
                DocStatusEnum.SPLITTING.getLabel(), DocStatusEnum.VECTORIZING.getLabel());
    }

    /**
     * 状态推进的公共实现：条件更新 + 抢占失败即抛
     *
     * <p>抛 409 而不是静默返回：调用方必须知道"这次任务不该继续了"。静默返回的话，
     * 管线会继续下载、解析、算向量，最后在 markCompleted 被拒，白烧一遍 embedding 调用——
     * 那是要花钱的。
     *
     * @param docId    文档主键
     * @param from     期望的当前状态
     * @param to       目标状态
     * @param fromName 当前状态中文名，拼提示语用
     * @param toName   目标状态中文名，拼提示语用
     */
    private void advance(Long docId, int from, int to, String fromName, String toName) {
        if (docId == null) {
            throw new BizException(400, "文档 id 不能为空");
        }
        // errorMsg 传 null = 清掉上一次的失败原因：重试成功的文档不该还挂着旧报错
        int rows = documentMapper.updateStatus(docId, from, to, null);
        if (rows == 0) {
            throw new BizException(409, "文档当前不在「" + fromName + "」状态，无法进入「" + toName
                    + "」：id=" + docId + "，可能有其它任务正在处理，或需要先重新入队");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markCompleted(Long docId, List<ChunkDraft> drafts) {
        if (drafts == null || drafts.isEmpty()) {
            // 0 块 = 解析没抽出文字（扫描版 PDF、加密文档、空文件）。标成"完成"
            // 会在库里埋一篇永远检索不到的文档，比标失败更难排查
            throw new BizException(400, "分块结果为空，不能标记为完成：id=" + docId);
        }
        KbDocument document = getIndexableDocument(docId);

        // ① 先抢状态（3→4）。抢不到立即抛，事务回滚——注意此时还没动任何块，
        //    "删除旧块再回滚"的浪费不会发生
        int rows = documentMapper.markCompleted(docId, STATUS_VECTORIZING, drafts.size());
        if (rows == 0) {
            throw new BizException(409, "文档当前不在「向量化中」状态，分块结果未保存：id=" + docId);
        }

        // ② 清旧块 + 写新块。同一事务内完成：中途失败会连 ① 一起回滚，
        //    不会留下"状态完成、块是旧的"这种自相矛盾的数据
        int removed = chunkMapper.removeByDocId(docId);
        chunkMapper.saveBatch(buildRows(document, drafts));
        // ③ 回写知识库统计（doc_count / chunk_count）：列表页的"X 篇 · X 块"读的就是这两个数。
        //    放在同一个事务里——块写完统计没更新和更新了块没写完一样是脏数据
        knowledgeMapper.refreshStats(document.getKbId());
        log.info("文档索引入库完成：docId={}，旧块={}，新块={}", docId, removed, drafts.size());
    }

    @Override
    public void markFailed(Long docId, Throwable error) {
        markFailed(docId, describe(error));
    }

    @Override
    public void markFailed(Long docId, String errorMsg) {
        if (docId == null) {
            return;
        }
        String message = truncate(errorMsg);
        int rows = documentMapper.markFailed(docId, message);
        if (rows == 0) {
            // 已是 4 完成或 5 失败：迟到的回调 / 重复回调，属正常乱序，只记 warn
            log.warn("标记失败未生效（文档已是终态）：docId={}，原因={}", docId, message);
            return;
        }
        log.warn("文档索引失败：docId={}，原因={}", docId, message);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void resetForRetry(Long docId) {
        getIndexableDocument(docId);
        int rows = documentMapper.resetForRetry(docId);
        if (rows == 0) {
            throw new BizException(409, "只有「失败」状态的文档可以重新入队：id=" + docId);
        }
        // 失败文档理论上没有块，但"先完成再被改坏"的脏数据存在，清掉是幂等且便宜的
        int removed = chunkMapper.removeByDocId(docId);
        log.info("文档已重新入队：docId={}，清理残留块={}", docId, removed);
    }

    @Override
    public List<ChunkVO> listChunks(Long docId) {
        getIndexableDocument(docId);
        return chunkMapper.listByDocId(docId);
    }

    /**
     * 把管线给的草稿组装成表行
     *
     * <p>kbId / docId / chunkIndex / contentLength / enabled 全部由这里填，
     * 调用方不需要（也不该）关心——它们都可以从"文档 + 顺序 + 文本"推导出来。
     *
     * @param document 文档实体，提供 kbId 与 docId
     * @param drafts   管线产物
     * @return 可直接批量插入的行
     */
    private List<KbChunk> buildRows(KbDocument document, List<ChunkDraft> drafts) {
        List<KbChunk> rows = new ArrayList<>(drafts.size());
        for (int i = 0; i < drafts.size(); i++) {
            ChunkDraft draft = drafts.get(i);
            if (draft == null || draft.getContent() == null || draft.getContent().isBlank()) {
                throw new BizException(400, "第 " + i + " 块内容为空，拒绝落库：id=" + document.getId());
            }
            KbChunk row = new KbChunk();
            row.setKbId(document.getKbId());
            row.setDocId(document.getId());
            row.setChunkIndex(i);
            row.setContent(draft.getContent());
            row.setContentLength(draft.getContent().length());
            row.setEmbedding(toVectorLiteral(draft.getEmbedding(), i));
            row.setMetadata(toJson(draft.getMetadata()));
            row.setEnabled(ENABLED_YES);
            rows.add(row);
        }
        return rows;
    }

    /**
     * float[] → pgvector 文本字面量 "[0.1,0.2,...]"
     *
     * <p>用 {@link Float#toString(float)} 而不是 {@code String.format("%.6f")}：
     * 格式化会丢低位精度，而向量比较是对 1024 个维度求和，精度损失会累积。
     * float 的十进制表示本身就是精确往返的，直接用最好。
     *
     * <p>维度不在 Java 侧校验（拿不到 kb_knowledge.dimension，多查一次库不值得）：
     * 维度不对时 PG 会明确报 "expected 1024 dimensions, not 768"，
     * 这句话比任何自定义提示都清楚，而且不会误判。
     *
     * @param vector     向量
     * @param chunkIndex 块序号，仅用于错误信息
     * @return pgvector 字面量
     */
    private String toVectorLiteral(float[] vector, int chunkIndex) {
        if (vector == null || vector.length == 0) {
            throw new BizException(400, "第 " + chunkIndex + " 块缺少向量，拒绝落库");
        }
        StringBuilder builder = new StringBuilder(vector.length * 8).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(vector[i]);
        }
        return builder.append(']').toString();
    }

    /**
     * metadata → JSON 字符串
     *
     * @param metadata 元数据，允许 null
     * @return JSON 字符串；为空返回 null（列允许空，别写 "{}" 混淆"有元数据但为空"）
     */
    private String toJson(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (JsonProcessingException e) {
            // 元数据里混进不可序列化的对象（如 InputStream）是调用方的 bug，
            // 但报错要指向"元数据"，而不是一句含糊的"序列化失败"
            throw new BizException(500, "分块元数据无法序列化为 JSON：" + e.getOriginalMessage());
        }
    }

    /**
     * 异常 → 一句话原因
     *
     * @param error 抛出的异常，允许 null
     * @return 带异常类型的原因，只有 message 时定位不到是哪一层抛的
     */
    private String describe(Throwable error) {
        if (error == null) {
            return "未知错误";
        }
        String message = error.getMessage();
        return error.getClass().getSimpleName()
                + (message == null || message.isBlank() ? "" : ": " + message);
    }

    /**
     * 截断错误信息，防止几十 KB 的堆栈进数据库
     *
     * @param message 原始原因
     * @return 不超过 {@link #MAX_ERROR_LENGTH} 的原因
     */
    private String truncate(String message) {
        if (message == null || message.isBlank()) {
            return "未知错误";
        }
        return message.length() <= MAX_ERROR_LENGTH
                ? message
                : message.substring(0, MAX_ERROR_LENGTH) + "...";
    }
}
