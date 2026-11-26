package com.qidianit.rag.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 操作日志（表 {@code sys_oper_log}）：后台管理的一次写操作记一行
 *
 * <p>由 {@code @OperLog} 注解 + {@code OperLogAspect} 切面自动写入，
 * 业务方法里看不到任何日志代码——埋点方式统一，成功失败都能记。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("sys_oper_log")
public class SysOperLog {

    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 动作标题（注解 value），如「新增用户」 */
    private String title;

    /** 业务类型：0 其它 1 新增 2 修改 3 删除 4 查询 5 导出 */
    private Integer businessType;

    /** 执行方法：类全名.方法名 */
    private String method;

    /** 请求方式：GET / POST / PUT / DELETE */
    private String requestMethod;

    /** 操作人 ID（网关透传的 X-User-Id） */
    private Long operUserId;

    /** 操作人名称（网关透传的 X-Username） */
    private String operName;

    /** 请求 URL */
    private String operUrl;

    /** 操作 IP */
    private String operIp;

    /** 入参 JSON（password / apiKey 等字段已脱敏为 ***） */
    private String operParam;

    /** 返回结果摘要（截断存储） */
    private String jsonResult;

    /** 结果：0 成功 1 失败 */
    private Integer operStatus;

    /** 失败原因 */
    private String errorMsg;

    /** 耗时毫秒 */
    private Long costTime;

    /** 操作时间，交给列默认值 CURRENT_TIMESTAMP */
    private LocalDateTime operTime;
}
