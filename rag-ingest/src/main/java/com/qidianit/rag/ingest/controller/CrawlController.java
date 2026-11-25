package com.qidianit.rag.ingest.controller;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.common.result.R;
import com.qidianit.rag.ingest.dto.CrawlTaskRequest;
import com.qidianit.rag.ingest.entity.CrawlLog;
import com.qidianit.rag.ingest.service.CrawlService;
import com.qidianit.rag.ingest.vo.CrawlTaskVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 采集管理接口
 *
 * <p>权限点对应 sys_menu 里的 crawl:task:list / add / edit / remove / run / crawl:log:list，
 * 按钮级校验在前端；服务端只认网关注入的 X-User-Id（信任边界在网关，不重复验签）。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ingest/crawl")
public class CrawlController {

    private final CrawlService crawlService;

    public CrawlController(CrawlService crawlService) {
        this.crawlService = crawlService;
    }

    @GetMapping("/tasks")
    public R<PageResult<CrawlTaskVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                           @RequestParam(defaultValue = "10") long pageSize,
                                           @RequestParam(required = false) String keyword,
                                           @RequestParam(required = false) String sourceType) {
        return R.ok(crawlService.page(pageNum, pageSize, keyword, sourceType));
    }

    @PostMapping("/tasks")
    public R<CrawlTaskVO> create(@RequestBody @Valid CrawlTaskRequest req,
                                 @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return R.ok(crawlService.create(req, userId));
    }

    @PutMapping("/tasks/{id}")
    public R<CrawlTaskVO> update(@PathVariable Long id,
                                 @RequestBody @Valid CrawlTaskRequest req,
                                 @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return R.ok(crawlService.update(id, req, userId));
    }

    @DeleteMapping("/tasks/{id}")
    public R<Void> delete(@PathVariable Long id) {
        crawlService.delete(id);
        return R.ok();
    }

    /** 立即执行：抢锁后丢线程池，接口立刻返回，前端靠轮询看 run_status */
    @PostMapping("/tasks/{id}/run")
    public R<Void> run(@PathVariable Long id) {
        crawlService.run(id);
        return R.ok();
    }

    @GetMapping("/tasks/{id}/logs")
    public R<PageResult<CrawlLog>> logs(@PathVariable Long id,
                                        @RequestParam(defaultValue = "1") long pageNum,
                                        @RequestParam(defaultValue = "10") long pageSize) {
        return R.ok(crawlService.logs(id, pageNum, pageSize));
    }
}
