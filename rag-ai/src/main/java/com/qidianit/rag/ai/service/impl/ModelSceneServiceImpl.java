package com.qidianit.rag.ai.service.impl;

import com.qidianit.rag.ai.dto.SceneBindRequest;
import com.qidianit.rag.ai.dto.SceneSortRequest;
import com.qidianit.rag.ai.entity.AiModel;
import com.qidianit.rag.ai.enums.SceneTypeEnum;
import com.qidianit.rag.ai.mapper.AiModelMapper;
import com.qidianit.rag.ai.mapper.AiModelSceneMapper;
import com.qidianit.rag.ai.service.ModelSceneService;
import com.qidianit.rag.ai.vo.ModelOptionVO;
import com.qidianit.rag.ai.vo.SceneModelVO;
import com.qidianit.rag.ai.vo.SceneVO;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 场景模型配置实现
 *
 * <p><b>为什么绑定时要校验模型类型</b>：场景和模型类型是"动作"与"能力"的关系。
 * 把向量模型绑到对话场景上，路由时能查到、工厂能造出对象、但一 call 就报
 * "不是 ChatModel"——错误发生在最远的调用点，排查要多翻两层。
 * 在入口挡掉，报错才落在离操作最近的地方。
 *
 * @author 戴着假发的程序员
 */
@Service
public class ModelSceneServiceImpl implements ModelSceneService {

    private static final Logger log = LoggerFactory.getLogger(ModelSceneServiceImpl.class);

    private final AiModelMapper modelMapper;

    private final AiModelSceneMapper sceneMapper;

    public ModelSceneServiceImpl(AiModelMapper modelMapper, AiModelSceneMapper sceneMapper) {
        this.modelMapper = modelMapper;
        this.sceneMapper = sceneMapper;
    }

    @Override
    public List<SceneVO> list() {
        List<SceneModelVO> bindings = sceneMapper.listSceneModels();
        // 按场景分组：一次查询 + 内存分组，比"五个场景查五次"少四次往返
        Map<SceneTypeEnum, List<SceneModelVO>> grouped = new EnumMap<>(SceneTypeEnum.class);
        for (SceneModelVO binding : bindings) {
            SceneTypeEnum scene = SceneTypeEnum.of(binding.getScene());
            if (scene == null) {
                // 表里有历史脏数据（场景枚举改名过）时不炸页面，只记一笔
                log.warn("忽略未知场景的模型绑定：scene={}，modelId={}", binding.getScene(), binding.getModelId());
                continue;
            }
            grouped.computeIfAbsent(scene, key -> new ArrayList<>()).add(binding);
        }

        List<SceneVO> result = new ArrayList<>(SceneTypeEnum.values().length);
        for (SceneTypeEnum scene : SceneTypeEnum.values()) {
            SceneVO vo = new SceneVO();
            vo.setScene(scene.getCode());
            vo.setLabel(scene.getLabel());
            vo.setDescription(scene.getDescription());
            vo.setModelType(scene.getModelType().getCode());
            vo.setModels(grouped.getOrDefault(scene, List.of()));
            result.add(vo);
        }
        return result;
    }

    @Override
    public List<ModelOptionVO> candidates(String sceneCode) {
        SceneTypeEnum scene = requireScene(sceneCode);
        return sceneMapper.listCandidates(scene.getCode(), scene.getModelType().getCode());
    }

    @Override
    public void bind(SceneBindRequest request) {
        SceneTypeEnum scene = requireScene(request.getScene());
        AiModel model = modelMapper.getById(request.getModelId());
        if (model == null) {
            throw new BizException(404, "模型不存在或已删除");
        }
        if (!scene.getModelType().getCode().equals(model.getModelType())) {
            throw new BizException(400, "场景「" + scene.getLabel() + "」只能用"
                    + scene.getModelType().getLabel() + "，当前选的是"
                    + describeType(model.getModelType()));
        }
        if (sceneMapper.countBySceneAndModel(scene.getCode(), model.getId()) > 0) {
            throw new BizException(409, "该模型已经绑定在这个场景里了");
        }
        Integer maxSort = sceneMapper.getMaxSort(scene.getCode());
        int sort = maxSort == null ? 1 : maxSort + 1;
        sceneMapper.saveBinding(scene.getCode(), model.getId(), sort);
        log.info("场景绑定模型 scene={} modelId={} sort={}", scene.getCode(), model.getId(), sort);
    }

    @Override
    public void unbind(String sceneCode, Long modelId) {
        SceneTypeEnum scene = requireScene(sceneCode);
        int rows = sceneMapper.removeBinding(scene.getCode(), modelId);
        if (rows == 0) {
            throw new BizException(404, "这条绑定不存在，可能已被移除");
        }
        log.info("场景解绑模型 scene={} modelId={}", scene.getCode(), modelId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void sort(SceneSortRequest request) {
        SceneTypeEnum scene = requireScene(request.getScene());
        List<Long> modelIds = request.getModelIds();

        // 先确认提交上来的每一个 id 都真的绑在这个场景里：
        // 否则一次误传会静默改掉别的场景的行（sort 是按 (scene, model_id) 定位的，
        // 传错 id 不会报错，只会更新 0 行，顺序看起来"没生效"）
        for (Long modelId : modelIds) {
            if (sceneMapper.countBySceneAndModel(scene.getCode(), modelId) == 0) {
                throw new BizException(400, "模型 " + modelId + " 未绑定在场景「" + scene.getLabel() + "」");
            }
        }
        for (int i = 0; i < modelIds.size(); i++) {
            sceneMapper.updateBindingSort(scene.getCode(), modelIds.get(i), i + 1);
        }
        log.info("场景重排 scene={} 顺序={}", scene.getCode(), modelIds);
    }

    /**
     * 校验并反查场景
     *
     * @param sceneCode 场景编码
     * @return 场景枚举
     */
    private SceneTypeEnum requireScene(String sceneCode) {
        SceneTypeEnum scene = SceneTypeEnum.of(sceneCode);
        if (scene == null) {
            throw new BizException(400, "未知场景：" + sceneCode);
        }
        return scene;
    }

    /**
     * 类型码转人话（报错文案用）
     *
     * @param modelType 类型码
     * @return 类型名称
     */
    private String describeType(Integer modelType) {
        return switch (modelType == null ? 0 : modelType) {
            case 1 -> "对话模型";
            case 2 -> "向量模型";
            case 3 -> "重排模型";
            default -> "未知类型";
        };
    }
}
