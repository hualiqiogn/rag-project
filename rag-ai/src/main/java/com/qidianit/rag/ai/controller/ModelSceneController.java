package com.qidianit.rag.ai.controller;

import com.qidianit.rag.ai.dto.SceneBindRequest;
import com.qidianit.rag.ai.dto.SceneSortRequest;
import com.qidianit.rag.ai.service.ModelSceneService;
import com.qidianit.rag.ai.vo.ModelOptionVO;
import com.qidianit.rag.ai.vo.SceneVO;
import com.qidianit.rag.common.result.R;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 场景模型配置接口
 *
 * <p>与模型管理分开成两个 Controller、两个路径前缀：
 * 它们的权限点不同（{@code ai:model:*} vs {@code ai:scene:edit}），
 * 混在一个类里以后加减权限会很难看清边界。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ai/scenes")
public class ModelSceneController {

    private final ModelSceneService modelSceneService;

    public ModelSceneController(ModelSceneService modelSceneService) {
        this.modelSceneService = modelSceneService;
    }

    /**
     * 全部场景及其绑定的模型
     *
     * @return 场景列表，models 按 sort 升序（第 1 个即当前生效的）
     */
    @GetMapping
    public R<List<SceneVO>> list() {
        return R.ok(modelSceneService.list());
    }

    /**
     * 某场景可绑定但尚未绑定的模型
     *
     * @param scene 场景编码：chat / rewrite / audit / embedding / rerank
     * @return 候选模型
     */
    @GetMapping("/{scene}/candidates")
    public R<List<ModelOptionVO>> candidates(@PathVariable String scene) {
        return R.ok(modelSceneService.candidates(scene));
    }

    /**
     * 绑定模型到场景（排在该场景最后）
     *
     * @param request 场景 + 模型
     * @return 空返回体
     */
    @PostMapping
    public R<Void> bind(@Valid @RequestBody SceneBindRequest request) {
        modelSceneService.bind(request);
        return R.ok();
    }

    /**
     * 解绑
     *
     * @param scene   场景编码
     * @param modelId 模型主键
     * @return 空返回体
     */
    @DeleteMapping("/{scene}/{modelId}")
    public R<Void> unbind(@PathVariable String scene, @PathVariable Long modelId) {
        modelSceneService.unbind(scene, modelId);
        return R.ok();
    }

    /**
     * 重排场景内的模型顺序
     *
     * @param request 场景 + 排好序的模型主键列表
     * @return 空返回体
     */
    @PutMapping("/sort")
    public R<Void> sort(@Valid @RequestBody SceneSortRequest request) {
        modelSceneService.sort(request);
        return R.ok();
    }
}
