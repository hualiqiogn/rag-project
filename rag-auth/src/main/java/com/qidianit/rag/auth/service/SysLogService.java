package com.qidianit.rag.auth.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.qidianit.rag.auth.entity.SysLoginLog;
import com.qidianit.rag.auth.entity.SysOperLog;

/**
 * 系统日志服务：登录日志 + 操作日志的写入与查询
 *
 * <p><b>写入必须吞异常</b>：日志是旁路动作，登录日志写失败导致用户登不进去，
 * 是典型的"旁路打崩主路"。落库失败只告警。
 *
 * @author 戴着假发的程序员
 */
public interface SysLogService {

    /**
     * 记录一次登录尝试（成功或失败都要记）
     *
     * @param log 登录日志内容
     */
    void recordLogin(SysLoginLog log);

    /**
     * 记录一次后台写操作（由 AOP 切面调用）
     *
     * @param log 操作日志内容
     */
    void recordOper(SysOperLog log);

    /**
     * 分页查询登录日志（时间倒序）
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页条数
     * @param username 账号模糊匹配，可空
     * @param status   结果过滤：0 成功 1 失败，null 不过滤
     * @return 分页结果
     */
    IPage<SysLoginLog> pageLogin(long pageNum, long pageSize, String username, Integer status);

    /**
     * 分页查询操作日志（时间倒序）
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页条数
     * @param title    动作标题模糊匹配，可空
     * @param operName 操作人模糊匹配，可空
     * @param status   结果过滤：0 成功 1 失败，null 不过滤
     * @return 分页结果
     */
    IPage<SysOperLog> pageOper(long pageNum, long pageSize, String title, String operName, Integer status);
}
