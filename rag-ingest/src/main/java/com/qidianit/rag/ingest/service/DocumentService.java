package com.qidianit.rag.ingest.service;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.ingest.vo.DocProgressVO;
import com.qidianit.rag.ingest.vo.DocumentVO;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 文档服务契约
 *
 * <p>能力分两批：查询（分页、详情）与上传。上传只负责"把文件收进来并落一条
 * status=0 的记录"，解析、分块、向量化不在本接口里，它们是索引管线的职责。
 *
 * <p>两条查询共享一个前提：<b>只能看到未删除的数据</b>。MyBatis-Plus 的逻辑删除
 * 只对它自己的 {@code selectById} 生效，手写 XML 不加 {@code deleted = 0} 就是全表扫，
 * 所以这个条件写在 SQL 里，而不是靠调用方记得传。
 *
 * @author 戴着假发的程序员
 */
public interface DocumentService {

    /**
     * 文档分页列表
     *
     * <p>先校验知识库是否存在，再查文档。顺序不能反：库被删除后文档行可能还在
     * （历史数据、或删库时逻辑删除没级联），直接查会返回一屏数据配一个
     * 已经不存在的前端面包屑，用户会以为是缓存没刷。
     *
     * @param kbId     所属知识库主键，必传
     * @param pageNum  页码，从 1 开始；小于 1 按 1 处理
     * @param pageSize 每页条数；分页插件上限 200，防止一次拉全表
     * @param docName  文档名称模糊匹配（不区分大小写），空白视为不过滤
     * @param status   文档状态 0~5，为 null 时不过滤（不能默认成 0，
     *                 否则"失败"和"完成"的文档永远筛不出来）
     * @return 分页结果，按 create_time desc, id desc 排序
     */
    PageResult<DocumentVO> page(Long kbId, long pageNum, long pageSize, String docName, Integer status);

    /**
     * 文档详情
     *
     * @param id 文档主键
     * @return 文档详情，含所属知识库名称
     */
    DocumentVO detail(Long id);

    /**
     * 上传文档到对象存储并登记入库
     *
     * <p>三个对外承诺：
     * <ol>
     *   <li>同一知识库下内容完全相同的文件只存一份，第二次上传直接返回老记录，
     *       响应里 {@code dedup=true}；</li>
     *   <li>入库成功时 {@code status} 一定是 0（待处理），后续由管线推进；</li>
     *   <li>返回值里没有 {@code filePath}，对象存储的 key 不出服务边界。</li>
     * </ol>
     *
     * @param kbId 目标知识库主键，必须存在且未删除
     * @param file 上传文件，大小上限由 multipart 配置决定（当前 50MB）
     * @return 新建或命中的文档，dedup 标识本次是否秒传
     */
    DocumentVO upload(Long kbId, MultipartFile file);

    /**
     * 批量查询处理进度（前端轮询）
     *
     * <p><b>为什么单独开一个方法而不是让前端轮询 {@link #page}</b>：列表方法带 docName /
     * fileMd5 / kbName（还 join 了知识库），每 2 秒拉一整页只为看状态变化，属于用大炮打蚊子。
     * 进度只查四列，入参是当前页的 id 列表，与分页、筛选条件完全解耦——用户在轮询期间
     * 翻页、改搜索词，都不会互相干扰。
     *
     * <p><b>状态中文名与进度百分比由后端算</b>（{@code DocStatusEnum}）：
     * 它们是状态机的语义，不是展示偏好。前端只负责画。
     *
     * <p>空 {@code ids} 返回空列表而不是抛 400：前端清空筛选、当前页没有数据时都会传空，
     * 让它报错只会逼前端写一堆 if。数量上限在实现里截断，防止手工拼一个超大 id 列表扫库。
     *
     * @param ids 文档 ID 集合，可以为空
     * @return 只包含"还存在且未删除"的文档，顺序不保证
     */
    List<DocProgressVO> progress(List<Long> ids);
}
