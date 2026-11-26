package com.qidianit.rag.auth.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.qidianit.rag.auth.entity.SysLoginLog;
import com.qidianit.rag.auth.entity.SysOperLog;
import com.qidianit.rag.auth.service.SysLogService;
import com.qidianit.rag.common.result.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 日志查询接口：登录日志 + 操作日志的分页浏览
 *
 * <p>日志是只读数据，只提供查询——改日志、删日志在审计场景里都是红线，
 * 所以连"按 ID 查详情"都只给分页里的整行返回，不提供任何写接口。
 *
 * <p>权限点 {@code sys:log:list} 在前端路由 meta 里校验（菜单管理页可配）；
 * 接口层信任网关的 JWT 验签结果，与项目里其它查询接口一致。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/auth/logs")
public class LogController {

    private final SysLogService sysLogService;

    public LogController(SysLogService sysLogService) {
        this.sysLogService = sysLogService;
    }

    /**
     * 分页查询登录日志
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页条数
     * @param username 账号模糊匹配，可空
     * @param status   结果过滤：0 成功 1 失败，空不过滤
     * @return 分页结果
     */
    @GetMapping("/login")
    public R<IPage<SysLoginLog>> loginLogs(@RequestParam(defaultValue = "1") long pageNum,
                                           @RequestParam(defaultValue = "10") long pageSize,
                                           @RequestParam(required = false) String username,
                                           @RequestParam(required = false) Integer status) {
        return R.ok(sysLogService.pageLogin(pageNum, pageSize, username, status));
    }

    /**
     * 分页查询操作日志
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页条数
     * @param title    动作标题模糊匹配，可空
     * @param operName 操作人模糊匹配，可空
     * @param status   结果过滤：0 成功 1 失败，空不过滤
     * @return 分页结果
     */
    @GetMapping("/oper")
    public R<IPage<SysOperLog>> operLogs(@RequestParam(defaultValue = "1") long pageNum,
                                         @RequestParam(defaultValue = "10") long pageSize,
                                         @RequestParam(required = false) String title,
                                         @RequestParam(required = false) String operName,
                                         @RequestParam(required = false) Integer status) {
        return R.ok(sysLogService.pageOper(pageNum, pageSize, title, operName, status));
    }
}
