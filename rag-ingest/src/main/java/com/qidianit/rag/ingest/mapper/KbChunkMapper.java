package com.qidianit.rag.ingest.mapper;

import com.qidianit.rag.ingest.entity.KbChunk;
import com.qidianit.rag.ingest.vo.ChunkVO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 分块持久层（kb_chunk，含 pgvector 向量列）
 *
 * <p><b>没有 update</b>：块是"整体重建"的产物，改一个字也要重算向量，逐块更新没有意义；
 * 重建统一走"按 doc_id 删光 + 重插"，这也是 pgvector 下最不容易出错的写法
 * （HNSW 索引随插入自动维护，不需要手工重建）。
 *
 * <p>所有 SQL 都在 {@code resources/mapper/KbChunkMapper.xml}，XML 里有两处 PG 扩展类型
 * 需要 {@code ::vector} / {@code ::jsonb} 强转，写错会在运行期才暴露。
 *
 * @author 戴着假发的程序员
 */
public interface KbChunkMapper {

    /**
     * 批量插入分块
     *
     * <p><b>为什么是一条多值 insert 而不是循环调单条</b>：一篇 30 页的 PDF 切出 200 块，
     * 循环插入就是 200 次网络往返，开着事务时全在同一个连接里排队，耗时差一个量级。
     * PG 单条语句参数上限 65535，按 8 列算一批能塞 8000 块，远大于单篇文档的块数，
     * 不需要再分批。
     *
     * <p>参数名 {@code chunks} 必须与 XML 里 {@code foreach} 的 collection 对上。
     *
     * @param chunks 待插入的块，<b>不能为空集合</b>（空集合会拼出 values 后什么都没有的非法 SQL，
     *               调用方负责判空）
     * @return 影响行数，应等于 chunks.size()
     */
    int saveBatch(@Param("chunks") List<KbChunk> chunks);

    /**
     * 删除某文档的全部块（重建索引前先清场）
     *
     * <p><b>物理删除，不是置 enabled = 0</b>：重建场景下旧块的内容和新块对不上，
     * 留着只会污染检索结果；{@code enabled} 是给"临时下线某篇文档"用的，不是给重建用的。
     *
     * <p>不带 kb_id 条件：doc_id 已是主键级筛选，{@code idx_chunk_doc} 直接命中，
     * 再加 kb_id 反而用不上索引的第二个维度。
     *
     * @param docId 文档主键
     * @return 删掉的行数，可用于日志与"重建前后块数变化"的对比
     */
    int removeByDocId(@Param("docId") Long docId);

    /**
     * 统计某文档的块数（校验落库结果用，比查全量快）
     *
     * @param docId 文档主键
     * @return 块数
     */
    int countByDocId(@Param("docId") Long docId);

    /**
     * 查某文档的分块列表（分块预览用）
     *
     * <p><b>不查 embedding</b>：1024 维 float 转文本约 10KB/块，一页 20 块就是 200KB
     * 的无用负载——前端展示分块不需要向量，向量只在"算距离"时有意义，
     * 而那件事发生在库内 SQL 里。
     *
     * <p>按 {@code chunk_index} 升序：这是块的原始顺序，拼接上下文必须靠它；
     * 按 id 排序只在重建后碰巧一致，不可依赖。
     *
     * @param docId 文档主键
     * @return 分块列表，不含向量
     */
    List<ChunkVO> listByDocId(@Param("docId") Long docId);
}
