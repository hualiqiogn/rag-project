package com.qidianit.rag.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qidianit.rag.auth.entity.SysLoginLog;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 登录日志 Mapper：写入走 BaseMapper.insert，查询在 XML（多条件分页）
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface SysLoginLogMapper extends BaseMapper<SysLoginLog> {

    /**
     * 分页查询登录日志（时间倒序）
     *
     * @param page     分页参数
     * @param username 账号模糊匹配，可空
     * @param status   结果过滤：0 成功 1 失败，null 不过滤
     * @return 分页结果
     */
    IPage<SysLoginLog> selectLoginLogPage(Page<SysLoginLog> page, @Param("username") String username,
                                          @Param("status") Integer status);
}
