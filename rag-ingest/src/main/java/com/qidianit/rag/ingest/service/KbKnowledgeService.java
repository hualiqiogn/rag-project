package com.qidianit.rag.ingest.service;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.ingest.dto.KbKnowledgeRequest;
import com.qidianit.rag.ingest.vo.KbKnowledgeVO;

/**
 * 知识库管理服务契约（增删改查）
 *
 * <p>与 {@link KbQueryService} 的分工要分清：那个接口只负责采集任务表单的
 * "启用知识库下拉"，一条只读 SQL；本接口才是知识库管理页的全部写操作与分页查询。
 * 之所以没合并，是因为采集模块已经依赖了 KbQueryService，
 * 把 CRUD 塞进去会让采集侧被动依赖一堆它用不到的写入方法。
 *
 * <p><b>审计字段由实现类自己从 {@code UserContext} 取</b>，不由 Controller 传参：
 * 少一个参数就少一个"前端能否伪造操作人"的口子——虽然这里传的是服务端 Long，
 * 但让接口形状本身表明"操作人不是入参"，比靠调用方自觉更可靠。
 *
 * <p>Controller 只依赖本接口，不 import 实现类。
 *
 * @author 戴着假发的程序员
 */
public interface KbKnowledgeService {

    /**
     * 知识库分页列表
     *
     * @param pageNum  页码，从 1 开始；小于 1 按 1 处理
     * @param pageSize 每页条数；会被收敛到 1~200，防止 pageSize=999999 拖死库
     * @param keyword  模糊匹配名称或编码，为空不过滤
     * @param status   0正常 1停用，为空不过滤
     * @return 分页结果，按 id 倒序
     */
    PageResult<KbKnowledgeVO> page(long pageNum, long pageSize, String keyword, Integer status);

    /**
     * 新增知识库
     *
     * <p>三条硬规则：编码不能重复（409）、分块重叠不得超过分块大小的一半（400）、
     * 模型与维度不给值就走默认（text-embedding-v4 / 1024）。
     *
     * @param req 新增请求，字段级校验已由 {@code @Valid} 完成
     * @return 新知识库主键
     */
    Long create(KbKnowledgeRequest req);

    /**
     * 编辑知识库
     *
     * <p>只改名称、描述、分块参数、状态。<b>编码、向量模型、维度一律不改</b>——
     * 编码是对外标识，模型与维度绑定了已入库向量的形状，
     * 改了等于让历史数据变成无法比距离的垃圾。
     *
     * @param id  知识库主键
     * @param req 编辑请求
     */
    void update(Long id, KbKnowledgeRequest req);

    /**
     * 删除知识库（逻辑删除）
     *
     * <p>删除前必须确认库内没有未删除的文档：知识库是文档与分块的上游，
     * 上游先没了，文档页会显示"所属知识库未知"，检索也没法过滤。
     * 有文档时抛 409，提示还剩多少篇。
     *
     * @param id 知识库主键
     */
    void remove(Long id);
}
