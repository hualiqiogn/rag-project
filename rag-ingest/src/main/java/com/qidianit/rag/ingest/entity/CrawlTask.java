package com.qidianit.rag.ingest.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 采集任务
 *
 * <p>状态字段全用 SMALLINT 存表里，代码里只用语义注释、不裸写数字：
 * status 0停用 1启用；run_status 0空闲 1运行中（CAS 抢锁用）。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("crawl_task")
public class CrawlTask {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String taskName;

    /** api（开放 JSON 接口）/ web（网页抓取）/ mock（内置样例，不依赖网络） */
    private String sourceType;

    private String sourceUrl;

    /** Spring 6 段 cron，如 0 0 3 * * ?；NULL = 不定时 */
    private String cronExpr;

    /**
     * 异构参数，PG 里是 jsonb：
     * mock: {"count":3,"topic":"..."}
     * api:  {"itemsPath":"resultList.result","titleField":"title","contentField":"abstractText",
     *        "urlField":"doi","urlPrefix":"https://doi.org/","maxItems":3}
     * web:  {"mode":"single","contentSelector":"article","maxItems":1}
     *
     * 读写都要 cast（见 CrawlTaskMapper.xml）：查询 ::text，写入 #{crawlConfig}::jsonb。
     */
    private String crawlConfig;

    /** 落库目标知识库 */
    private Long kbId;

    /** 0停用 1启用 */
    private Integer status;

    /** 0空闲 1运行中 */
    private Integer runStatus;

    /** 最近一次执行的一句话结果，列表页直接看 */
    private String lastMessage;

    private LocalDateTime lastRunTime;

    /** 下一次定时触发时间（调度器维护） */
    private LocalDateTime nextRunTime;

    private Integer totalCount;
    private Integer successCount;
    private Integer failCount;

    private Integer deleted;
    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;
}
