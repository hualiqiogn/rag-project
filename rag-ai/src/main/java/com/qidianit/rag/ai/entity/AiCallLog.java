package com.qidianit.rag.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 调用明细（表 {@code ai_call_log}）：一次模型调用一行。
 *
 * <p>entity 是表的镜像，不做任何加工——统计口径（按 trace_id 串一次提问、
 * 按 user+time 算用量、按 scene+time 箋成本）都留给 XML 里的查询去聚合。
 *
 * <p>{@link TableId}(AUTO) 不是可有可无的：MyBatis-Plus 默认主键策略是
 * 雪花 ID（ASSIGN_ID），不标的话 insert 会生成一串 19 位 id 塞进去，
 * AUTO_INCREMENT 形同虚设，id 还会大到前端 JS 精度丢失。
 */
@Data
@TableName("ai_call_log")
public class AiCallLog {

    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 链路 ID：一次提问下所有调用（检索前的改写、embedding、主回答）共用，串起来看总账 */
    private String traceId;

    /** 会话 ID（定时任务/后台任务可为空） */
    private String sessionId;

    /** 用户 ID（系统任务为空） */
    private Long userId;

    /** 场景：chat / rewrite / audit / embedding / rerank */
    private String scene;

    /** 实际调用的模型（改写可能用便宜的小模型，主回答用 qwen-plus，所以要单独记） */
    private String modelCode;

    private Integer promptTokens;

    private Integer completionTokens;

    private Integer totalTokens;

    /** 耗时毫秒 */
    private Long costTime;

    /** 0 成功 1 失败 */
    private Integer callStatus;

    /** 失败原因（入库前截断到 500，超长会直接把整条 insert 带崩） */
    private String errorMsg;

    /** 落库时间交给列默认值 CURRENT_TIMESTAMP，insert 不用带这个字段 */
    private LocalDateTime createTime;
}
