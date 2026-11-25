package com.qidianit.rag.ingest.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 采集日志（只增不改，所以没有 update / deleted）
 *
 * <p>crawl_status 0成功 1失败。排查"这条为什么没采进来"全靠它。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("crawl_log")
public class CrawlLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    /** 本次抓取的目标地址（mock 任务是 mock:// 虚拟地址） */
    private String url;

    /** 0成功 1失败 */
    private Integer crawlStatus;

    private String message;

    /** 该地址产出的文档条数 */
    private Integer itemCount;

    /** 耗时（毫秒） */
    private Long costTime;

    private LocalDateTime crawlTime;
}
