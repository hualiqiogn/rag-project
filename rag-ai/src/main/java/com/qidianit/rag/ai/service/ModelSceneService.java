package com.qidianit.rag.ai.service;

import com.qidianit.rag.ai.dto.SceneBindRequest;
import com.qidianit.rag.ai.dto.SceneSortRequest;
import com.qidianit.rag.ai.vo.ModelOptionVO;
import com.qidianit.rag.ai.vo.SceneVO;

import java.util.List;

/**
 * 场景模型配置服务
 *
 * <p>“哪个场景用哪个模型”从配置文件搬到表里之后，这一层就是它的唯一入口。
 * 业务代码只认场景枚举，不认模型——换供应商改的是数据，不是代码。
 *
 * @author 戴着假发的程序员
 */
public interface ModelSceneService {

    /**
     * 全部场景及其绑定的模型（按 sort 升序）
     *
     * @return 场景列表，顺序与 {@code SceneTypeEnum} 声明顺序一致
     */
    List<SceneVO> list();

    /**
     * 某场景可绑定但尚未绑定的模型
     *
     * @param scene 场景编码
     * @return 候选模型
     */
    List<ModelOptionVO> candidates(String scene);

    /**
     * 绑定：新绑的排在该场景最后（先不上场，调整顺序后才生效）
     *
     * @param request 场景 + 模型
     */
    void bind(SceneBindRequest request);

    /**
     * 解绑
     *
     * @param scene   场景编码
     * @param modelId 模型主键
     */
    void unbind(String scene, Long modelId);

    /**
     * 按提交顺序重排场景内的模型
     *
     * @param request 场景 + 排好序的模型主键列表
     */
    void sort(SceneSortRequest request);
}
