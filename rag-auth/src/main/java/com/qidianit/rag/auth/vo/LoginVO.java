package com.qidianit.rag.auth.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 登录结果 / 当前用户信息
 *
 * <p>前端拿到这个对象就够渲染整个后台了：Token 用来请求，
 * roles 决定"是不是管理员"，perms 决定"哪颗按钮能点"，
 * menus 决定"侧边栏显示哪些项"。
 *
 * @author 戴着假发的程序员
 */
@Data
public class LoginVO {

    /** JWT，前端存 localStorage，每次请求放 Authorization: Bearer xxx */
    private String token;

    /**
     * 刷新令牌：只在 /auth/refresh 使用，有效期更长，不能访问业务接口。
     * access token 过期后前端拿它静默换新，用户无感。
     */
    private String refreshToken;

    /** 过期秒数，前端可据此做过期提醒（/auth/me 不返回 token，此项为 null） */
    private Long expiresIn;

    private Long userId;

    private String username;

    private String nickname;

    private String avatar;

    /**
     * 用户类型：1 后台管理用户 / 2 前台注册用户
     *
     * <p>前端登录后靠它分流首页：1 进后台控制台，2 进 AI 助手。
     * 这比"看 roles 里有没有 ADMIN"可靠——将来多一个后台角色也不会漏判。
     */
    private Integer userType;

    /** 角色标识列表，如 ["ADMIN"] */
    private List<String> roles;

    /** 按钮级权限点，如 ["ai:model:add","sys:user:list"] */
    private List<String> perms;

    /** 菜单树（只含 M/C，F 按钮不进树） */
    private List<MenuVO> menus;

    /** 上次登录时间（登录接口返回的是"这一次之前"的时间，用于首页提示） */
    private LocalDateTime lastLoginTime;
}
