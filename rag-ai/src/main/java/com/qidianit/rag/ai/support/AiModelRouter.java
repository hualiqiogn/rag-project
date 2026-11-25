package com.qidianit.rag.ai.support;

import com.qidianit.rag.ai.entity.AiModel;
import com.qidianit.rag.ai.enums.SceneTypeEnum;
import com.qidianit.rag.ai.mapper.AiModelSceneMapper;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 场景路由：只回答"这个场景有哪几个模型可以用"，按优先级排好。
 *
 * <p>它不造对象（那是工厂的事）、不记账（那是网关的事），
 * 也不判断"该不该降级"（那是调用方的事）。职责越窄，越好替换。
 *
 * <p>查出来的列表已经过滤掉"没配 Key"和"已停用"的模型——这些模型留着也调不通，
 * 带上它们只会让降级链在工厂里抛异常，把整条链拖死。
 *
 * @author 戴着假发的程序员
 */
@Component
public class AiModelRouter {

    private static final Logger log = LoggerFactory.getLogger(AiModelRouter.class);

    private final AiModelSceneMapper modelSceneMapper;

    public AiModelRouter(AiModelSceneMapper modelSceneMapper) {
        this.modelSceneMapper = modelSceneMapper;
    }

    /**
     * 取某场景的候选模型（降级链，sort 小的在前）
     *
     * @param sceneType 场景
     * @return 至少一个可用模型
     * @throws BizException 该场景没有配置任何可用模型时抛出
     */
    public List<AiModel> candidates(SceneTypeEnum sceneType) {
        List<AiModel> models = modelSceneMapper.selectEnabledByScene(sceneType.getCode());
        if (models == null || models.isEmpty()) {
            log.warn("场景 {} 没有可用模型", sceneType.getCode());
            throw new BizException(500, "场景「" + sceneType.getLabel()
                    + "」没有可用模型，请先到大模型管理里配置并填写 API Key");
        }
        return models;
    }
}
