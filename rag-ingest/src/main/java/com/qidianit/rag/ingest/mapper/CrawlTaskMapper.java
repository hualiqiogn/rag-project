package com.qidianit.rag.ingest.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qidianit.rag.ingest.dto.CrawlTaskRequest;
import com.qidianit.rag.ingest.entity.CrawlTask;
import com.qidianit.rag.ingest.vo.CrawlTaskVO;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 采集任务持久层
 *
 * @author 戴着假发的程序员
 */
public interface CrawlTaskMapper extends BaseMapper<CrawlTask> {

    List<CrawlTaskVO> selectPage(@Param("keyword") String keyword,
                                 @Param("sourceType") String sourceType,
                                 @Param("offset") long offset,
                                 @Param("size") long size);

    long selectPageCount(@Param("keyword") String keyword,
                         @Param("sourceType") String sourceType);

    /**
     * CAS 抢锁：只有 run_status=0 时才置 1。
     * 返回 1 = 抢到可以执行；0 = 正在跑，拒绝本次请求。
     */
    int casStartRun(@Param("id") Long id);

    /** 回写运行态（run_status 必须复位，否则任务永远显示运行中） */
    int updateRunResult(@Param("id") Long id,
                        @Param("lastMessage") String lastMessage,
                        @Param("totalCount") int totalCount,
                        @Param("successCount") int successCount,
                        @Param("failCount") int failCount);

    /** 编辑：crawl_config 需要 ::jsonb cast，所以不能走 updateById */
    int updateTask(@Param("id") Long id,
                   @Param("req") CrawlTaskRequest req,
                   @Param("userId") Long userId);

    /**
     * 新增：crawl_config 是 jsonb，MP 的 insert 会按 varchar 发语句，
     * PG 直接报 "column crawl_config is of type jsonb but expression is of type
     * character varying"。所以新增也必须走自定义语句显式 cast。
     */
    int createTask(CrawlTask task);

    /** 按 id 查单条（带 kbName），新增/编辑后回显用 */
    CrawlTaskVO selectVoById(@Param("id") Long id);

    /** 调度扫描：启用中、空闲、cron 非空 */
    List<CrawlTask> selectScheduled(@Param("now") LocalDateTime now);

    int updateNextRunTime(@Param("id") Long id, @Param("nextRunTime") LocalDateTime nextRunTime);
}
