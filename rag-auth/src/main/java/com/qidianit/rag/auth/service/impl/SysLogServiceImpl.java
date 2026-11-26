package com.qidianit.rag.auth.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.auth.entity.SysLoginLog;
import com.qidianit.rag.auth.entity.SysOperLog;
import com.qidianit.rag.auth.mapper.SysLoginLogMapper;
import com.qidianit.rag.auth.mapper.SysOperLogMapper;
import com.qidianit.rag.auth.service.SysLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 系统日志服务实现：两张日志表的写入与查询
 *
 * <p>写入侧全程吞异常（旁路动作不碰主路），查询侧正常抛——
 * 查询失败该让用户看到错误，吞了反而变成"页面显示空白还不知道为什么"。
 *
 * @author 戴着假发的程序员
 */
@Service
public class SysLogServiceImpl implements SysLogService {

    private static final Logger log = LoggerFactory.getLogger(SysLogServiceImpl.class);

    private final SysLoginLogMapper loginLogMapper;

    private final SysOperLogMapper operLogMapper;

    public SysLogServiceImpl(SysLoginLogMapper loginLogMapper, SysOperLogMapper operLogMapper) {
        this.loginLogMapper = loginLogMapper;
        this.operLogMapper = operLogMapper;
    }

    /**
     * 记录一次登录尝试
     *
     * @param log 登录日志内容
     */
    @Override
    public void recordLogin(SysLoginLog log) {
        if (log == null) {
            return;
        }
        try {
            loginLogMapper.insert(log);
        } catch (Exception e) {
            // 登录日志写失败不能挡登录：用户看到"登录失败但账号其实没错"才是事故
            SysLogServiceImpl.log.warn("登录日志落库失败：username={}", log.getUsername(), e);
        }
    }

    /**
     * 记录一次后台写操作
     *
     * @param log 操作日志内容
     */
    @Override
    public void recordOper(SysOperLog log) {
        if (log == null) {
            return;
        }
        try {
            operLogMapper.insert(log);
        } catch (Exception e) {
            SysLogServiceImpl.log.warn("操作日志落库失败：title={}", log.getTitle(), e);
        }
    }

    /**
     * 分页查询登录日志
     *
     * @param pageNum  页码
     * @param pageSize 每页条数
     * @param username 账号模糊匹配
     * @param status   结果过滤
     * @return 分页结果
     */
    @Override
    public IPage<SysLoginLog> pageLogin(long pageNum, long pageSize, String username, Integer status) {
        return loginLogMapper.selectLoginLogPage(new Page<>(pageNum, pageSize), username, status);
    }

    /**
     * 分页查询操作日志
     *
     * @param pageNum  页码
     * @param pageSize 每页条数
     * @param title    动作标题模糊匹配
     * @param operName 操作人模糊匹配
     * @param status   结果过滤
     * @return 分页结果
     */
    @Override
    public IPage<SysOperLog> pageOper(long pageNum, long pageSize, String title, String operName, Integer status) {
        return operLogMapper.selectOperLogPage(new Page<>(pageNum, pageSize), title, operName, status);
    }
}
