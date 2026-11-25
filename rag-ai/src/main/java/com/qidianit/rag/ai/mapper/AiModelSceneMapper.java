package com.qidianit.rag.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qidianit.rag.ai.entity.AiModel;
import com.qidianit.rag.ai.entity.AiModelScene;
import com.qidianit.rag.ai.vo.ModelOptionVO;
import com.qidianit.rag.ai.vo.SceneModelVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 场景 → 模型映射 Mapper
 *
 * <p>继承 {@link BaseMapper} 只是为了跟项目里其他 Mapper 保持一致；
 * 这张表是 (scene, model_id) 复合主键，BaseMapper 的单表方法套不上，
 * <b>所有增删改查都走本接口声明的方法</b>，别调 {@code selectById} 这类默认方法。
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface AiModelSceneMapper extends BaseMapper<AiModelScene> {

    /**
     * 查某场景下所有"真能调"的模型，按 sort 升序 —— 这就是降级链
     *
     * <p>{@code api_key is not null} 这个条件是必须的：配了场景但没填 Key 的模型
     * 根本调不通。在 SQL 里提前过滤，比丢给工厂抛异常好——工厂抛异常会中断整条降级链，
     * 一个没配 Key 的备用模型能把整个场景拖死。
     *
     * <p>同时过滤 {@code status = 0}：停用是运营手段，停用的模型不该继续参与降级。
     *
     * @param scene 场景编码
     * @return 可用模型，sort 小的在前；没有时返回空列表（由路由层决定报什么错）
     */
    List<AiModel> selectEnabledByScene(@Param("scene") String scene);

    /**
     * 查全部场景绑定（场景配置页一次取全）
     *
     * @return 绑定明细，按场景、sort 排序
     */
    List<SceneModelVO> listSceneModels();

    /**
     * 查某场景可绑定、但还没绑的模型
     *
     * <p>过滤掉已绑的，是为了让"可选列表"与"已选列表"不重叠——
     * 重叠的话用户会看到一个已经在列表里的模型，点一下报"已绑定"，纯属浪费一次交互。
     *
     * @param scene     场景编码
     * @param modelType 该场景要求的模型类型
     * @return 可绑定的模型
     */
    List<ModelOptionVO> listCandidates(@Param("scene") String scene,
                                       @Param("modelType") Integer modelType);

    /**
     * 判断某模型是否已绑定到某场景
     *
     * @param scene   场景编码
     * @param modelId 模型主键
     * @return 已绑定的条数，0 表示没绑
     */
    int countBySceneAndModel(@Param("scene") String scene, @Param("modelId") Long modelId);

    /**
     * 统计某模型被多少个场景引用（删除模型前的护栏）
     *
     * @param modelId 模型主键
     * @return 引用数
     */
    int countByModel(@Param("modelId") Long modelId);

    /**
     * 查场景内当前最大 sort，新绑定的模型排在最后
     *
     * @param scene 场景编码
     * @return 最大 sort；场景内没有绑定时返回 null
     */
    Integer getMaxSort(@Param("scene") String scene);

    /**
     * 绑定模型到场景
     *
     * @param scene   场景编码
     * @param modelId 模型主键
     * @param sort    顺序
     * @return 影响行数
     */
    int saveBinding(@Param("scene") String scene,
                    @Param("modelId") Long modelId,
                    @Param("sort") Integer sort);

    /**
     * 解绑
     *
     * @param scene   场景编码
     * @param modelId 模型主键
     * @return 影响行数
     */
    int removeBinding(@Param("scene") String scene, @Param("modelId") Long modelId);

    /**
     * 更新单个绑定在场景内的顺序
     *
     * @param scene   场景编码
     * @param modelId 模型主键
     * @param sort    新顺序
     * @return 影响行数
     */
    int updateBindingSort(@Param("scene") String scene,
                          @Param("modelId") Long modelId,
                          @Param("sort") Integer sort);
}
