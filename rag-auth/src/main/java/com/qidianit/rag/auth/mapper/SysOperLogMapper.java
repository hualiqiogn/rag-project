package com.qidianit.rag.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qidianit.rag.auth.entity.SysOperLog;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 操作日志 Mapper：写入走 BaseMapper.insert，查询在 XML（多条件分页）
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface SysOperLogMapper extends BaseMapper<SysOperLog> {

    /**
     * 分页查询操作日志（时间倒序）
     *
     * @param page     分页参数
     * @param title    动作标题模糊匹配，可空
     * @param operName 操作人模糊匹配，可空
     * @param status   结果过滤：0 成功 1 失败，null 不过滤
     * @return 分页结果
     */
    IPage<SysOperLog> selectOperLogPage(Page<SysOperLog> page, @Param("title") String title,
                                        @Param("operName") String operName, @Param("status") Integer status);
}
