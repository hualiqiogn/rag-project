package com.qidianit.rag.ingest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 采集任务新增 / 编辑请求
 *
 * <p>crawlConfig 由前端按 sourceType 组装成 JSON 字符串提交，
 * 后端不校验它的内部结构——三种来源的参数 schema 完全不同，校验放在执行引擎里
 * 按来源各自做，报错信息才能说清楚缺的是哪个键。
 *
 * @author 戴着假发的程序员
 */
@Data
public class CrawlTaskRequest {

    @NotBlank(message = "任务名称不能为空")
    @Size(max = 100, message = "任务名称不能超过 100 字")
    private String taskName;

    @NotBlank(message = "来源类型不能为空")
    private String sourceType;

    /** api / web 必填，mock 可以为空 */
    @Size(max = 1000, message = "来源地址不能超过 1000 字")
    private String sourceUrl;

    /** Spring 6 段 cron，可空 = 仅手动执行 */
    @Size(max = 50, message = "cron 表达式不能超过 50 字")
    private String cronExpr;

    /** JSONB 参数，以 JSON 字符串提交 */
    private String crawlConfig;

    @NotNull(message = "必须指定落库的知识库")
    private Long kbId;

    /** 0停用 1启用 */
    private Integer status;
}
