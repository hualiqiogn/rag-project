package com.qidianit.rag.ingest.mapper;

import com.qidianit.rag.ingest.dto.KbKnowledgeRequest;
import com.qidianit.rag.ingest.entity.KbKnowledge;
import com.qidianit.rag.ingest.vo.KbKnowledgeVO;
import com.qidianit.rag.ingest.vo.KbOptionVO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 知识库持久层
 *
 * <p>同时服务两个场景，方法按用途分成两组：
 * <ol>
 *   <li>采集任务表单的下拉（{@link #selectOptions}、{@link #countById}）；</li>
 *   <li>知识库管理页的增删改查（分页、详情、编码查重、文档计数、写入、逻辑删除）。</li>
 * </ol>
 *
 * <p>所有 SQL 都在 {@code resources/mapper/KbKnowledgeMapper.xml} 里，
 * 不用注解 SQL——这张表的语句带 resultMap 和动态条件，注解里写会很难读。
 *
 * @author 戴着假发的程序员
 */
public interface KbKnowledgeMapper {

    // ------------------------------------------------------------------
    // 下拉（采集任务表单）
    // ------------------------------------------------------------------

    /**
     * 查询启用的知识库下拉项
     *
     * @return 只含 id / kbName / kbCode 的轻量列表，按 id 升序
     */
    List<KbOptionVO> selectOptions();

    /**
     * 校验 kbId 是否存在，避免任务挂在一个不存在的库上
     *
     * @param id 知识库主键
     * @return 命中条数，0 表示不存在或已删除
     */
    long countById(@Param("id") Long id);

    // ------------------------------------------------------------------
    // 管理页
    // ------------------------------------------------------------------

    /**
     * 知识库分页列表
     *
     * @param keyword 模糊匹配名称或编码，为空则不过滤
     * @param status  0正常 1停用；为空则不过滤
     * @param offset  偏移量，由 (pageNum - 1) * pageSize 算出
     * @param size    每页条数
     * @return 当前页数据，按 id 倒序（新建的排在前面）
     */
    List<KbKnowledgeVO> selectPage(@Param("keyword") String keyword,
                                   @Param("status") Integer status,
                                   @Param("offset") long offset,
                                   @Param("size") long size);

    /**
     * 与 {@link #selectPage} 同条件的总数
     *
     * <p>不用 MyBatis-Plus 的 IPage 自动 count：这里的 where 条件是动态拼的，
     * 两条语句共用同一段 &lt;sql&gt; 片段，改条件时不会出现"列表和总数对不上"。
     *
     * @param keyword 模糊匹配名称或编码，为空则不过滤
     * @param status  0正常 1停用；为空则不过滤
     * @return 总记录数
     */
    long selectPageCount(@Param("keyword") String keyword,
                         @Param("status") Integer status);

    /**
     * 按主键查单条（编辑回显、新增后回显）
     *
     * @param id 知识库主键
     * @return 未删除的记录，不存在或已逻辑删除时返回 null
     */
    KbKnowledgeVO selectVoById(@Param("id") Long id);

    /**
     * 编码查重
     *
     * <p><b>故意不加 {@code deleted = 0}</b>：表上的 {@code uk_kb_code} 是物理唯一约束，
     * 逻辑删除的行依然占着那个编码。只查未删除的行，会出现"校验通过但 insert 报唯一冲突"，
     * 用户看到的是一句数据库异常，而不是"编码已存在"。
     *
     * @param kbCode    待校验的编码
     * @param excludeId 编辑时排除自己；新增传 null
     * @return 命中条数，>0 表示编码被占用
     */
    long countByCode(@Param("kbCode") String kbCode, @Param("excludeId") Long excludeId);

    /**
     * 统计库内未删除的文档数，删除知识库前的门槛校验
     *
     * @param kbId 知识库主键
     * @return 未删除文档条数
     */
    long countDocByKbId(@Param("kbId") Long kbId);

    /**
     * 新增知识库
     *
     * <p>走自定义语句而不是 MP 的 insert：需要显式列出 embedding_model / dimension
     * 的兜底值，同时把 id 回填给调用方（useGeneratedKeys）。
     *
     * @param kb 待写入的知识库，字段已由 Service 补全非空值
     * @return 影响行数
     */
    int insertKb(KbKnowledge kb);

    /**
     * 编辑知识库
     *
     * <p>只更新可编辑列，{@code kb_code} / {@code embedding_model} / {@code dimension} /
     * {@code doc_count} / {@code chunk_count} 不在 set 列表里——它们由建库和写入方维护，
     * 让管理页能改会直接毁掉已有向量与调用方引用。
     *
     * @param id      知识库主键
     * @param req     编辑请求
     * @param userId  操作人，写入 update_by
     * @return 影响行数，0 表示记录不存在或已被删除
     */
    int updateKb(@Param("id") Long id,
                 @Param("req") KbKnowledgeRequest req,
                 @Param("userId") Long userId);

    /**
     * 逻辑删除（置 deleted = 1，绝不物理删除）
     *
     * @param id     知识库主键
     * @param userId 操作人，写入 update_by
     * @return 影响行数
     */
    int logicDelete(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * 重算某知识库的文档数与分块数（索引管线入库完成后回写）
     *
     * <p>不写增量（chunk_count + n）：文档重建索引会先删旧块再写新块，
     * 增量在"重跑"场景下必然多加；直接用子查询按实际数据重算，
     * 数字永远等于库里的真实状态，重跑多少次都不会漂。
     *
     * @param kbId 知识库主键
     * @return 影响行数，0 表示知识库不存在
     */
    int refreshStats(@Param("kbId") Long kbId);

    /**
     * 按主键查知识库实体（索引管线取分块策略与向量维度）
     *
     * <p>为什么管线不复用管理页的 VO：管线要的是 {@code chunkSize / chunkOverlap / dimension}
     * 这三个"策略参数"，走 VO 会顺带把 doc_count、create_time 这些展示字段一起拉出来，
     * 而且 VO 的字段随页面需求变——页面加一列，管线就多拿一列无用数据。
     *
     * @param id 知识库主键
     * @return 未删除的知识库实体，不存在返回 null
     */
    KbKnowledge getById(@Param("id") Long id);
}
