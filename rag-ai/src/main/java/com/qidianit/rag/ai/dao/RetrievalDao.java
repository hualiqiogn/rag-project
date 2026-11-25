package com.qidianit.rag.ai.dao;

import com.qidianit.rag.ai.vo.RetrievalChunkVO;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 向量检索 DAO（只读 PostgreSQL 的 kb_chunk / kb_knowledge / kb_document）
 *
 * <p>不叫 Mapper，因为它不是 MyBatis 那一套：PG 是另一条数据源，走
 * {@link NamedParameterJdbcTemplate} 手写 SQL。这样"哪张表归 MyBatis、哪张表归 JDBC"
 * 在包名上一眼可见，不会被误当成第二个 SqlSessionFactory。
 *
 * <p><b>为什么自己写 SQL 而不是用 PgVectorStore</b>：那个自动装配会另建一张
 * {@code vector_store} 表，和业务表 {@code kb_chunk} 是两套结构，
 * 按库过滤、按文档下块、chunk_index 排序这些语义在那边根本没有落脚点。
 *
 * <p><b>相似度必须用</b> {@code 1 - (embedding <=> vec)}：
 * <ul>
 *   <li>{@code <=>} 是余弦距离，换成 {@code <->}（欧氏距离）不报错，
 *       但语义检索的排序会整体走偏——这种"不报错的错"最难查；</li>
 *   <li>距离是"越小越近"，取负号才变成"越大越相关"，否则排序方向反了；</li>
 *   <li>向量参数要 {@code cast(cast(:vec as text) as vector)}：
 *       JDBC 传进来的是 varchar，先转 text 再转 vector，
 *       少了 text 这层在部分驱动下会报类型不匹配。</li>
 * </ul>
 *
 * @author 戴着假发的程序员
 */
@Repository
public class RetrievalDao {

    /** 检索结果的行映射，列名与 SQL 别名一一对应 */
    private static final RowMapper<RetrievalChunkVO> CHUNK_ROW_MAPPER = (rs, rowNum) -> {
        RetrievalChunkVO chunk = new RetrievalChunkVO();
        chunk.setChunkId(rs.getLong("chunk_id"));
        chunk.setKbId(rs.getLong("kb_id"));
        chunk.setDocId(rs.getLong("doc_id"));
        chunk.setChunkIndex(rs.getInt("chunk_index"));
        chunk.setContent(rs.getString("content"));
        double score = rs.getDouble("score");
        chunk.setScore(rs.wasNull() ? null : score);
        return chunk;
    };

    /** 按 ID 回查时的行映射：历史消息不重算距离，score 恒为 null */
    private static final RowMapper<RetrievalChunkVO> CHUNK_BY_ID_ROW_MAPPER = (rs, rowNum) -> {
        RetrievalChunkVO chunk = new RetrievalChunkVO();
        chunk.setChunkId(rs.getLong("chunk_id"));
        chunk.setKbId(rs.getLong("kb_id"));
        chunk.setDocId(rs.getLong("doc_id"));
        chunk.setChunkIndex(rs.getInt("chunk_index"));
        chunk.setContent(rs.getString("content"));
        return chunk;
    };

    private final NamedParameterJdbcTemplate pgJdbcTemplate;

    public RetrievalDao(@Qualifier("pgJdbcTemplate") NamedParameterJdbcTemplate pgJdbcTemplate) {
        this.pgJdbcTemplate = pgJdbcTemplate;
    }

    /**
     * 按查询向量召回最相关的知识块
     *
     * <p>先在内层算相似度并按库/启用状态过滤，再在外层按相似度阈值筛——
     * 不能把 {@code score} 写进同一层的 where（SQL 里 select 别名不能直接用于 where），
     * 也不能省略过滤：召回的块不相关时，宁可让模型说"资料里没有"，
     * 也不要它拿一堆噪声硬编答案。
     *
     * @param vectorLiteral 查询向量的文本字面量，形如 {@code [0.1,0.2,...]}
     * @param kbId          限定知识库；为 null 表示全部知识库
     * @param topK          召回条数
     * @param threshold     相似度下限 0~1，低于它的块直接丢弃
     * @return 命中的块，按相似度倒序；无命中时为空列表
     */
    public List<RetrievalChunkVO> listRelevantChunk(String vectorLiteral, Long kbId, int topK, double threshold) {
        StringBuilder sql = new StringBuilder(512);
        sql.append("select t.chunk_id, t.kb_id, t.doc_id, t.chunk_index, t.content, t.score ")
                .append("from ( ")
                .append("  select c.id as chunk_id, c.kb_id, c.doc_id, c.chunk_index, c.content, ")
                .append("         1 - (c.embedding <=> cast(cast(:vec as text) as vector)) as score ")
                .append("  from kb_chunk c ")
                .append("  join kb_knowledge k on k.id = c.kb_id and k.deleted = 0 ")
                .append("  join kb_document d on d.id = c.doc_id and d.deleted = 0 ")
                .append("  where c.enabled = 1 and c.embedding is not null ");
        if (kbId != null) {
            sql.append("    and c.kb_id = :kbId ");
        }
        sql.append(") t where t.score >= :threshold ")
                .append("order by t.score desc ")
                .append("limit :topK");

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("vec", vectorLiteral)
                .addValue("kbId", kbId)
                .addValue("threshold", threshold)
                .addValue("topK", topK);
        return pgJdbcTemplate.query(sql.toString(), params, CHUNK_ROW_MAPPER);
    }

    /**
     * 按块 ID 批量回查（历史消息补引用用）
     *
     * <p>历史消息里只存了块 ID 数组，展示"文档 X · 第 N 块"和原文要点开抽屉时，
     * 必须回表拿 doc_id / chunk_index / content。一次 in 查询取完，避免 N+1。
     *
     * @param chunkIds 块 ID 列表；允许为空
     * @return 块 ID → 块的映射；入参为空时返回空 Map
     */
    public Map<Long, RetrievalChunkVO> mapChunkByIds(List<Long> chunkIds) {
        if (chunkIds == null || chunkIds.isEmpty()) {
            return Map.of();
        }
        String sql = "select c.id as chunk_id, c.kb_id, c.doc_id, c.chunk_index, c.content "
                + "from kb_chunk c where c.id in (:ids)";
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("ids", chunkIds);
        List<RetrievalChunkVO> rows = pgJdbcTemplate.query(sql, params, CHUNK_BY_ID_ROW_MAPPER);
        Map<Long, RetrievalChunkVO> result = new LinkedHashMap<>(rows.size());
        for (RetrievalChunkVO row : rows) {
            result.put(row.getChunkId(), row);
        }
        return result;
    }

    /**
     * 判断某个知识库下是否存在可检索的块
     *
     * <p>问答前的轻量预检：库是空的就直接给出"知识库里还没有可用资料"，
     * 省掉一次大模型调用。
     *
     * @param kbId 知识库 ID；为 null 时统计全部知识库
     * @return 可用块数
     */
    public int countEnabledChunk(Long kbId) {
        StringBuilder sql = new StringBuilder("select count(*) from kb_chunk c where c.enabled = 1");
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (kbId != null) {
            sql.append(" and c.kb_id = :kbId");
            params.addValue("kbId", kbId);
        }
        Integer count = pgJdbcTemplate.queryForObject(sql.toString(), params, Integer.class);
        return count == null ? 0 : count;
    }

    /**
     * 把 float 向量转成 pgvector 的文本字面量
     *
     * <p>用 {@link StringBuilder} 手工拼而不是 JSON 库：这里没有引号、没有键名，
     * 就是 {@code [1.0,2.0]}，专门的序列化器反而绕。
     *
     * @param vector 向量
     * @return 形如 {@code [0.1,0.2]} 的字面量
     */
    public static String toVectorLiteral(float[] vector) {
        StringBuilder builder = new StringBuilder(vector.length * 12);
        builder.append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                builder.append(',');
            }
            // Locale 无关的 toString：某些区域设置下逗号会变小数点，直接破坏 JSON 结构
            builder.append(Float.toString(vector[i]));
        }
        builder.append(']');
        return builder.toString();
    }

    /**
     * 把块列表按"累计字符数不超预算"截断
     *
     * <p>检索是按相似度排的，所以从前往后加，超预算就停——保留的是最相关的那些块，
     * 而不是随机截断。截断后引用编号和实际送进模型的块始终一致，不会出现
     * "正文标了 [5] 但模型根本没见过第 5 块"。
     *
     * @param chunks      按相似度倒序的块
     * @param maxChars    上下文字符预算；小于等于 0 表示不限制
     * @return 截断后的块列表
     */
    public static List<RetrievalChunkVO> limitByChars(List<RetrievalChunkVO> chunks, int maxChars) {
        if (chunks == null || chunks.isEmpty() || maxChars <= 0) {
            return chunks == null ? List.of() : chunks;
        }
        List<RetrievalChunkVO> result = new ArrayList<>(chunks.size());
        int used = 0;
        for (RetrievalChunkVO chunk : chunks) {
            int length = chunk.getContent() == null ? 0 : chunk.getContent().length();
            if (!result.isEmpty() && used + length > maxChars) {
                break;
            }
            result.add(chunk);
            used += length;
        }
        return result;
    }
}
