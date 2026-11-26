package com.qidianit.rag.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 登录日志（表 {@code sys_login_log}）：每次登录尝试（成功或失败）记一行
 *
 * <p>失败也要记，而且要记 username——排查撞库看的是失败记录，
 * 不是成功记录。user_id 失败时可能取不到，允许为 null。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("sys_login_log")
public class SysLoginLog {

    /** 主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用户 ID（登录失败且账号不存在时为 null） */
    private Long userId;

    /** 登录账号（失败时也要记，方便排查撞库） */
    private String username;

    /** 登录 IP（取 X-Forwarded-For 第一段，最初客户端） */
    private String ip;

    /** 登录地点（教学项目留空，可接第三方 IP 库） */
    private String location;

    /** 浏览器（从 User-Agent 粗解析） */
    private String browser;

    /** 操作系统（从 User-Agent 粗解析） */
    private String os;

    /** 结果：0 成功 1 失败 */
    private Integer loginStatus;

    /** 提示信息，如 密码错误 / 账号已锁定 */
    private String msg;

    /** 登录时间，交给列默认值 CURRENT_TIMESTAMP */
    private LocalDateTime loginTime;
}
