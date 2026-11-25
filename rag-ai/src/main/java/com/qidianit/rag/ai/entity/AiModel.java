package com.qidianit.rag.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 大模型配置（表 {@code ai_model}）
 *
 * <p>实体是表的镜像，不做加工：{@code api_key} 存的就是 AES 密文，
 * 加解密只在 Service 与模型工厂里发生——实体本身不知道怎么解密，
 * 也就不会出现"随手打日志把明文 key 打出来"这种事。
 *
 * <p>{@link TableId}(AUTO)：不标的话 MyBatis-Plus 默认用雪花 ID，
 * 自增列形同虚设，19 位 id 还会在前端 JS 里丢精度。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("ai_model")
public class AiModel {

    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 显示名称，如 通义千问-Plus */
    private String modelName;

    /** 调用名称，如 qwen-plus / text-embedding-v4 */
    private String modelCode;

    /** 厂商：dashscope / ollama / openai 兼容（deepseek、moonshot 都走兼容协议） */
    private String provider;

    /** 类型：1 对话 2 向量 3 重排，见 {@code ModelTypeEnum} */
    private Integer modelType;

    /** 接口地址；Ollama 本地模型必填，其余留空走各家默认地址 */
    private String baseUrl;

    /** API Key 的 AES-GCM 密文；Ollama 本地模型可为空 */
    private String apiKey;

    /** 向量维度，仅 model_type=2 有效，必须与 kb_chunk.embedding 的列定义一致 */
    private Integer dimension;

    /** 温度，0.00~2.00，越大越发散 */
    private BigDecimal temperature;

    /** 核采样阈值，0.00~1.00 */
    private BigDecimal topP;

    /** 单次最大输出 token */
    private Integer maxTokens;

    /** 是否默认模型：0 否 1 是（同类型内唯一，Service 层用事务保证） */
    private Integer isDefault;

    /** 状态：0 启用 1 停用 */
    private Integer status;

    /** 显示顺序 */
    private Integer sort;

    /** 备注 */
    private String remark;

    /** 逻辑删除：0 未删 1 已删 */
    private Integer deleted;

    /** 创建人 ID */
    private Long createBy;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新人 ID */
    private Long updateBy;

    /** 更新时间 */
    private LocalDateTime updateTime;
}
