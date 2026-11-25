package com.qidianit.rag.ingest.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 采集任务列表行（比实体多一个 kbName，列表页直接显示不用二次查询）
 *
 * @author 戴着假发的程序员
 */
@Data
public class CrawlTaskVO {

    private Long id;
    private String taskName;
    private String sourceType;
    private String sourceUrl;
    private String cronExpr;
    /** JSON 字符串，前端解析后按 sourceType 渲染成结构化表单 */
    private String crawlConfig;
    private Long kbId;
    private String kbName;
    /** 0停用 1启用 */
    private Integer status;
    /** 0空闲 1运行中 */
    private Integer runStatus;
    private String lastMessage;
    private LocalDateTime lastRunTime;
    private LocalDateTime nextRunTime;
    private Integer totalCount;
    private Integer successCount;
    private Integer failCount;
    private LocalDateTime createTime;
}
