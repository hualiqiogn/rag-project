package com.qidianit.rag.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户实体（对应 rag_auth.sys_user）
 *
 * <p>三个必须讲清楚的点：
 * <ol>
 *   <li>{@code password} 上加 {@link JsonIgnore}——任何直接把 PO 返回给前端的写法
 *       都会泄露 BCrypt 密文，虽然不可逆，但等于把"爆破靶子"送出去了；</li>
 *   <li>{@code deleted} 字段不用写 {@code @TableLogic}，Nacos 里的
 *       {@code mybatis-plus.global-config.db-config.logic-delete-field} 已经全局指定，
 *       所以 select 会自动追加 {@code and deleted = 0}；</li>
 *   <li>时间类型用 {@code LocalDateTime} 而不是 {@code Date}，配合 Jackson 的
 *       {@code yyyy-MM-dd HH:mm:ss} 全局格式，前端拿到的就是可读字符串。</li>
 * </ol>
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("sys_user")
public class SysUser {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 登录账号，唯一索引 uk_username */
    private String username;

    /**
     * 用户类型：1 后台管理用户，2 前台注册用户
     *
     * <p><b>这个字段永远不接受前端传值</b>：后台建号固定写 1、前台注册固定写 2。
     * 一旦允许前端指定，前台用户只要在注册请求里塞一个 {@code userType:1}
     * 就能把自己变成后台账号——典型的参数提权漏洞。
     */
    private Integer userType;

    /** BCrypt 密文，$2a$ 开头 60 位，不可逆 */
    @JsonIgnore
    private String password;

    /** 昵称，界面显示用 */
    private String nickname;

    private String avatar;

    private String email;

    private String phone;

    /** 0未知 1男 2女 */
    private Integer gender;

    private Long deptId;

    /** 0正常 1禁用（禁用后禁止登录） */
    private Integer status;

    /** 连续登录失败次数，达阈值锁定 */
    private Integer loginFailCount;

    /** 锁定到期时间，null=未锁定 */
    private LocalDateTime lockUntil;

    private LocalDateTime lastLoginTime;

    private String lastLoginIp;

    private LocalDateTime pwdUpdateTime;

    private String remark;

    /** 0未删 1已删（全局逻辑删除字段） */
    private Integer deleted;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;
}
