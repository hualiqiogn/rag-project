package com.qidianit.rag.ingest.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.qidianit.rag.ingest.entity.KbDocument;
import com.qidianit.rag.ingest.vo.DocProgressVO;
import com.qidianit.rag.ingest.vo.DocumentVO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 知识库文档持久层
 *
 * <p>三类用途混在一个 Mapper 里，是因为它们操作的是同一张表、同一批业务概念：
 * <ul>
 *   <li>采集侧写入：判重（{@link #countBySource}）与冗余计数（{@link #incrementDocCount}）；</li>
 *   <li>管理侧只读：分页列表（{@link #selectVoPage}）与详情（{@link #selectVoById}）；</li>
 *   <li>上传侧写入：秒传判重（{@link #getByMd5}）与新增（{@link #insertDoc}）。</li>
 * </ul>
 *
 * <p><b>所有 SQL 都在 {@code resources/mapper/KbDocumentMapper.xml}</b>。
 * 原先这两条短语句是写在注解里的，看似省事，但和"SQL 只放 XML"的约定冲突——
 * 一条在注解、一条在 XML 的表最难维护，找 SQL 的人得两处翻。
 * 迁移后方法签名与语义完全不变，采集侧无需改动。
 *
 * @author 戴着假发的程序员
 */
public interface KbDocumentMapper extends BaseMapper<KbDocument> {

    /**
     * 按 (kb_id, source_url) 判重，采集入库前调用
     *
     * <p>为什么不用标题判重：标题会改，URL 才是外部内容的唯一标识。
     * 41 号种子脚本用的是同一个键，两边语义必须一致，否则会出现
     * "脚本插过的数据采集时又插一遍"。
     *
     * @param kbId      目标知识库主键
     * @param sourceUrl 采集来源 URL
     * @return 命中条数，大于 0 表示已存在，跳过入库
     */
    long countBySource(@Param("kbId") Long kbId, @Param("sourceUrl") String sourceUrl);

    /**
     * 知识库冗余计数 +1
     *
     * <p>列表页显示"已灌多少文档"不该每次 count(*)，所以用一个计数列扛着。
     * 这个操作只在采集成功写入一条文档时调用，不参与管理页的查询路径。
     *
     * @param kbId 目标知识库主键
     * @return 影响行数
     */
    int incrementDocCount(@Param("kbId") Long kbId);

    /**
     * 文档分页列表（连表带出知识库名称）
     *
     * <p><b>XML 里不写 limit / offset</b>：分页交给 MyBatis-Plus 的
     * PaginationInnerInterceptor 处理，它已经按 {@code DbType.POSTGRE_SQL}
     * 生成方言正确的语句。手写 limit 会跟插件打架，翻页直接错位。
     *
     * <p>方法名带 Vo 前缀是为了不和 {@code BaseMapper.selectPage} 撞名——
     * 撞了之后调错一个，返回的就是没有 kbName 的实体分页，编译期还发现不了。
     *
     * @param page    分页参数，由 Service 构造（页码 + 每页条数）
     * @param kbId    所属知识库主键，固定条件
     * @param docName 文档名称模糊匹配，为空不过滤
     * @param status  文档状态，为 null 不过滤
     * @return 分页结果，records 为 {@link DocumentVO}
     */
    IPage<DocumentVO> selectVoPage(IPage<DocumentVO> page,
                                   @Param("kbId") Long kbId,
                                   @Param("docName") String docName,
                                   @Param("status") Integer status);

    /**
     * 文档详情（连表带出知识库名称）
     *
     * @param id 文档主键
     * @return 未删除的文档，不存在时返回 null
     */
    DocumentVO selectVoById(@Param("id") Long id);

    /**
     * 按 (kb_id, file_md5) 查未删除文档，用于上传秒传判定
     *
     * <p>为什么去重范围限定在"同一知识库"而不是全局：
     * 同一份文件可能既要进"医疗文献库"又要进"内部规范库"，
     * 全局去重会让第二个库永远拿不到这份内容。MD5 相同只说明字节一样，
     * 归属哪个库是业务决定，不能由存储层替他决定。
     *
     * <p>返回 VO 而不是实体，是因为秒传要直接响应用户，需要 kbName、createTime
     * 这些由查询补齐的字段；返回实体还得再查一次库。
     *
     * @param kbId    目标知识库主键
     * @param fileMd5 文件内容 MD5，32 位小写十六进制
     * @return 命中的最新一条文档，没有则返回 null
     */
    DocumentVO getByMd5(@Param("kbId") Long kbId, @Param("fileMd5") String fileMd5);

    /**
     * 新增一条上传文档
     *
     * <p>没有用 {@code BaseMapper.insert}，是因为要显式写 {@code deleted = 0}
     * 与 {@code create_time}：表上虽然有默认值，但默认值是"建表时的决定"，
     * 一旦哪天被改成 not null 无默认，插入就会在运行期才炸。写死更稳。
     *
     * <p>主键由 BIGSERIAL 生成，通过 {@code useGeneratedKeys} 回填到实体的 id，
     * 调用方拿 doc.getId() 就能立刻回查，不用再按 md5 反查一次。
     *
     * @param doc 待入库文档，必须有 kbId / docName / filePath / status / sourceType
     * @return 影响行数，正常为 1
     */
    int insertDoc(KbDocument doc);

    /**
     * 采集去重插入：来源 URL 已存在时不插
     *
     * <p>取代"先 count 再 insert"：两步之间别的采集任务可能插同一条，
     * 两边都判重通过就重复入库。单条 SQL 的 where not exists 在同一事务里
     * 看得到已提交行，并发下由数据库自己保证幂等。
     *
     * @param doc 待插入文档，插入成功时回填主键
     * @return 1 插入成功，0 已存在被跳过
     */
    int insertIfAbsent(KbDocument doc);

    // ==================== 索引管线：实体查询与状态推进 ====================

    /**
     * 按主键查文档实体（管线入口用）
     *
     * <p>为什么不复用 {@code selectVoById}：管线下一步要拿着 {@code filePath}
     * 去 MinIO 取文件，而 VO 刻意没有这个字段（存储路径不出网）。实体是表的镜像，
     * 内部流程用它、对外响应用 VO，两边不混。
     *
     * @param id 文档主键
     * @return 未删除的文档实体，不存在返回 null
     */
    KbDocument getEntityById(@Param("id") Long id);

    /**
     * 批量查处理进度（前端轮询用）
     *
     * <p>只查四个字段，但<b>必须是批量</b>：一条文档一次查询的写法，
     * 前端一页 10 条就是 10 个请求 × 每 2 秒一次，网关日志会难看到无法排查。
     *
     * <p>查不到的 id（已被删除）直接不返回：调用方按"没返回 = 不存在"处理即可，
     * 不需要为删除造一个额外的状态值。
     *
     * @param ids 文档 ID 集合，<b>不能为空</b>——空集合会拼出 {@code in ()} 的非法 SQL
     * @return 进度列表，顺序不保证
     */
    List<DocProgressVO> listProgressByIds(@Param("ids") List<Long> ids);

    /**
     * 状态推进（条件更新，拿状态当锁）
     *
     * <p>{@code where status = #{fromStatus}} 是这条 SQL 的全部意义：两个线程同时处理
     * 同一篇文档时，只有一个能把 0 改成 1，另一个影响 0 行、被 Service 判定为
     * "已有任务在处理"直接放弃。去掉这个条件，两份任务会各切一遍块、各插一遍向量，
     * chunk 直接翻倍——异步管线最典型的坑。
     *
     * <p>{@code errorMsg} 每次都会覆盖：推进到中间态时传 null 表示"清掉上一次的失败原因"，
     * 否则文档重试成功后，页面还挂着上一次的报错，看起来像又失败了。
     * 所以必须写 {@code jdbcType=VARCHAR}，null 才能被 PG 正确识别。
     *
     * <p>{@code update_by} 不在这里更新：状态推进是系统行为，异步线程里没有用户身份
     * （ThreadLocal 不跨线程），写 null 比写个假 id 诚实。
     *
     * @param id         文档主键
     * @param fromStatus 期望的当前状态，不匹配则影响 0 行
     * @param toStatus   目标状态
     * @param errorMsg   失败原因，中间态传 null（清空）
     * @return 影响行数，0 表示状态已被别人改过
     */
    int updateStatus(@Param("id") Long id,
                     @Param("fromStatus") Integer fromStatus,
                     @Param("toStatus") Integer toStatus,
                     @Param("errorMsg") String errorMsg);

    /**
     * 标记完成：status=4 + 回填 chunk_count + 清空 error_msg（同一条 SQL）
     *
     * <p>三个字段必须一起改：分两次 update 会出现"状态已完成但 chunk_count 还是 0"
     * 的中间态被列表页读到，用户看到"已完成、0 块"会以为数据丢了。
     * 它们本来就是同一次业务变更的结果，放一条语句里没有额外成本。
     *
     * @param id         文档主键
     * @param fromStatus 期望的当前状态（正常是 3 向量化中）
     * @param chunkCount 实际落库的块数
     * @return 影响行数，0 表示状态已被别人改过（Service 应回滚整个事务）
     */
    int markCompleted(@Param("id") Long id,
                      @Param("fromStatus") Integer fromStatus,
                      @Param("chunkCount") Integer chunkCount);

    /**
     * 标记失败：status=5 + 记录 error_msg
     *
     * <p>条件写成 {@code status in (0,1,2,3)} 而不是固定某个状态：失败可能发生在任意一步
     * （下载、解析、清洗、分块、向量化），一条 SQL 覆盖所有"未终结"状态。
     * <b>刻意排除 4（已完成）</b>：已完成的文档不该被迟到的失败回调改回失败——
     * 重试场景下"新任务失败"与"旧任务成功"可能乱序到达，保护完成状态比记录错误重要。
     * 5（失败）也排除：重复的失败回调直接无效，不覆盖第一次的原因。
     *
     * @param id       文档主键
     * @param errorMsg 失败原因，已由 Service 截断
     * @return 影响行数，0 表示文档已是终态（无需处理）
     */
    int markFailed(@Param("id") Long id, @Param("errorMsg") String errorMsg);

    /**
     * 重置为待处理（人工重试入口）
     *
     * <p>只允许从 5（失败）重置：已完成（4）想重跑应该叫"重建索引"，那是另一条路径
     * （要先清块），混在一起会让"点重试"变成不可预期的大动作。处理中（1/2/3）
     * 更不能重置——别人正在跑，重置只会制造双跑。
     *
     * <p>同时清 error_msg 与 chunk_count：失败文档理论上没有块，但"先完成再被改坏"
     * 的脏数据存在，清零是幂等的正确做法。
     *
     * @param id 文档主键
     * @return 影响行数，0 表示当前不是失败态
     */
    int resetForRetry(@Param("id") Long id);

    /**
     * 秒传命中未完成文档时重置为待处理
     *
     * <p>与 resetForRetry 的区别：后者只认 status=5，而秒传可能命中 0/1/2/3
     * 任意中间态（上次管线卡住、服务重启）。这些文档正文还在 MinIO、key 由
     * MD5 决定不会重复上传，但状态不是完成态就不该当"秒传成功"返回。
     * where 里带 status != 4，已完成的不动。
     *
     * @param id 文档主键
     * @return 影响行数
     */
    int resetForReindex(@Param("id") Long id);
}
