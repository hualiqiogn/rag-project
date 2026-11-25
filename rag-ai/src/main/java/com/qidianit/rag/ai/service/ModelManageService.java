package com.qidianit.rag.ai.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.ai.dto.ModelRequest;
import com.qidianit.rag.ai.vo.ModelOptionVO;
import com.qidianit.rag.ai.vo.ModelTestVO;
import com.qidianit.rag.ai.vo.ModelVO;

import java.util.List;

/**
 * 大模型管理服务
 *
 * <p>职责边界：只管"配置的增删改查 + 连通性测试"。
 * 选哪个模型是路由层（AiModelRouter）的事，怎么把配置变成对象是工厂（ModelFactory）的事——
 * 这一层不碰 Prompt、不碰检索，也就不需要知道 RAG 是什么。
 *
 * @author 戴着假发的程序员
 */
public interface ModelManageService {

    /**
     * 分页列表（Key 已脱敏）
     *
     * @param pageNum   页码，从 1 开始
     * @param pageSize  每页条数，服务端上限 200
     * @param modelType 类型筛选，可空
     * @param keyword   名称 / 编码模糊匹配，可空
     * @return 分页结果
     */
    Page<ModelVO> page(long pageNum, long pageSize, Integer modelType, String keyword);

    /**
     * 启用中的模型下拉
     *
     * @param modelType 类型筛选，可空表示全部
     * @return 下拉项
     */
    List<ModelOptionVO> options(Integer modelType);

    /**
     * 新增模型
     *
     * @param request 模型配置，apiKey 必填（明文）
     * @return 新模型主键
     */
    Long create(ModelRequest request);

    /**
     * 修改模型
     *
     * @param request 模型配置；apiKey 留空表示保持原 Key 不变
     */
    void update(ModelRequest request);

    /**
     * 删除模型（逻辑删除）
     *
     * <p>被场景引用时拒绝删除：删了之后场景配置里会留下一条指向空记录的绑定，
     * 路由时直接报"没有可用模型"，而管理员完全看不出是自己删模型导致的。
     *
     * @param id 主键
     */
    void remove(Long id);

    /**
     * 连通性测试
     *
     * <p>失败不抛异常，把供应商返回的原因放进结果里——测试按钮的意义
     * 就是"告诉我为什么不通"，抛 500 反而把最有用的信息丢掉了。
     *
     * @param id 主键
     * @return 测试结果
     */
    ModelTestVO test(Long id);
}
