package com.qidianit.rag.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 场景 → 模型映射（表 {@code ai_model_scene}）
 *
 * <p>一个场景可以绑多个模型，{@code sort} 小的先上，构成降级链；
 * 同一个模型也可以出现在多个场景里。
 *
 * <p><b>没有 @TableId</b>：这张表的主键是 (scene, model_id) 复合主键，
 * MyBatis-Plus 的自增/雪花策略套不上。所以实体的增删改查全部走 XML，
 * 不调用 {@code BaseMapper} 的单表方法——硬套会生成只按一个字段的 where，
 * 一不留神就把同场景的其他绑定一起改了。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("ai_model_scene")
public class AiModelScene {

    /** 场景编码：chat / rewrite / audit / embedding / rerank */
    private String scene;

    /** 模型主键，对应 ai_model.id */
    private Long modelId;

    /** 同场景内的优先顺序，小的先上 */
    private Integer sort;

    /** 更新时间（由列定义 ON UPDATE 自动维护，代码不写） */
    private LocalDateTime updateTime;
}
