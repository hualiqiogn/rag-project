package com.qidianit.rag.ai.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.ai.dto.ModelRequest;
import com.qidianit.rag.ai.service.ModelManageService;
import com.qidianit.rag.ai.vo.ModelOptionVO;
import com.qidianit.rag.ai.vo.ModelTestVO;
import com.qidianit.rag.ai.vo.ModelVO;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.result.R;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 大模型管理接口
 *
 * <p>路径 {@code /ai/models} 走网关的 {@code /api/ai/**} 规则（StripPrefix=1），
 * 前端调用时写 {@code /ai/models} 即可，不需要改 Nacos 路由。
 *
 * <p><b>列表永远不返回明文 Key</b>：不是这一层过滤的，是 VO 里压根没有这个字段。
 * 靠"记得别返回"是不可靠的，靠"结构上不可能返回"才是可靠的。
 *
 * <p>权限点：{@code ai:model:list / add / edit / remove / test}，
 * 由网关与前端 hasPerm 控制；后端只做登录态校验，不在代码里硬编码角色名。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ai/models")
public class ModelController {

    private final ModelManageService modelManageService;

    public ModelController(ModelManageService modelManageService) {
        this.modelManageService = modelManageService;
    }

    /**
     * 分页列表
     *
     * @param pageNum   页码，默认 1
     * @param pageSize  每页条数，默认 10，上限 200
     * @param modelType 类型筛选：1 对话 2 向量 3 重排，可空
     * @param keyword   名称 / 编码模糊匹配，可空
     * @return 分页结果（Key 为打码值）
     */
    @GetMapping
    public R<Page<ModelVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                 @RequestParam(defaultValue = "10") long pageSize,
                                 @RequestParam(required = false) Integer modelType,
                                 @RequestParam(required = false) String keyword) {
        return R.ok(modelManageService.page(pageNum, pageSize, modelType, keyword));
    }

    /**
     * 模型下拉（只返回启用中的）
     *
     * @param modelType 类型筛选：1 对话 2 向量 3 重排，可空表示全部
     * @return 下拉项
     */
    @GetMapping("/options")
    public R<List<ModelOptionVO>> options(@RequestParam(required = false) Integer modelType) {
        return R.ok(modelManageService.options(modelType));
    }

    /**
     * 新增模型
     *
     * @param request 模型配置，apiKey 必填（明文，后端负责加密）
     * @return 新模型主键
     */
    @PostMapping
    public R<Long> create(@Valid @RequestBody ModelRequest request) {
        return R.ok(modelManageService.create(request));
    }

    /**
     * 修改模型
     *
     * <p>id 放在请求体里：与项目里其他编辑接口保持一致，
     * 但这里显式判一次，避免 body 漏传 id 时落到一句语义含糊的 400。
     *
     * @param request 模型配置，apiKey 留空表示不修改原 Key
     * @return 空返回体
     */
    @PutMapping
    public R<Void> update(@Valid @RequestBody ModelRequest request) {
        if (request.getId() == null) {
            throw new BizException(400, "缺少模型 id");
        }
        modelManageService.update(request);
        return R.ok();
    }

    /**
     * 删除模型（逻辑删除）
     *
     * <p>被场景引用时返回 409，提示先去场景配置解绑。
     *
     * @param id 主键
     * @return 空返回体
     */
    @DeleteMapping("/{id}")
    public R<Void> remove(@PathVariable Long id) {
        modelManageService.remove(id);
        return R.ok();
    }

    /**
     * 连通性测试
     *
     * <p>同步调用，正常 3~5 秒返回。失败也是 200 + success=false，
     * 让前端能把供应商的原始报错展示出来，而不是一个笼统的 500。
     *
     * @param id 主键
     * @return 测试结果
     */
    @PostMapping("/{id}/test")
    public R<ModelTestVO> test(@PathVariable Long id) {
        return R.ok(modelManageService.test(id));
    }
}
