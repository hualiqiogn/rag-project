package com.qidianit.rag.auth.service;

import com.qidianit.rag.auth.dto.LoginRequest;
import com.qidianit.rag.auth.vo.LoginVO;

/**
 * 认证服务契约（接口）
 *
 * <p>本项目 Service 层统一约定：<b>接口放 {@code service} 包，实现放 {@code service.impl} 包</b>。
 * Controller 只认这个接口，永远不 import 实现类。
 *
 * <p><b>为什么一定要这层接口</b>（课堂上会被学生问"就一个实现，何必多写一个文件"）：
 * <ol>
 *   <li><b>契约与实现分离</b>：接口里只有"能做什么"，参数和返回值的含义写在这里；
 *       实现里是"怎么做"，换算法不动调用方。</li>
 *   <li><b>Spring AOP 的落点</b>：{@code @Transactional}、日志、缓存这些横切逻辑，
 *       本质是"给接口方法套代理"。先有接口，才有稳定的切点。</li>
 *   <li><b>将来必然分叉</b>：本项目后面 auth 会拆出"账号密码登录 / 手机验证码登录 / 第三方登录"，
 *       同一个 {@code login} 契约多种实现，接口是唯一不返工的位置。</li>
 * </ol>
 *
 * <p>接口里<b>不写</b>：{@code @Service}（那是实现的事）、{@code @Transactional}（代理织在实现上）、
 * 任何 private 辅助方法（契约只描述对外能力）。
 *
 * @author 戴着假发的程序员
 */
public interface AuthService {

    /**
     * 账号密码登录
     *
     * <p>校验顺序固定：查用户 → 是否禁用 → 是否锁定 → 密码是否正确 → 角色是否为空。
     * 失败时抛 {@code BizException}，由全局异常处理器转成统一响应体。
     * 无论成败，都会写一条 {@code sys_login_log}（失败也要记，排查撞库看的是失败记录）。
     *
     * @param req       登录请求（用户名 + 明文密码），已通过 {@code @Valid} 校验
     * @param ip        客户端真实 IP，只用于日志与登录痕迹，不参与鉴权判断
     * @param userAgent 浏览器 UA 原文，日志里粗解析出浏览器与操作系统
     * @return 登录成功信息：Token、角色、权限点、菜单树
     */
    LoginVO login(LoginRequest req, String ip, String userAgent);

    /**
     * 查询当前登录用户
     *
     * <p>前端刷新页面后用它恢复状态，因此<b>不返回 Token</b>（Token 还在浏览器里，不必重发）。
     *
     * @param userId 网关验签后通过 {@code X-User-Id} 透传进来的用户主键
     */
    LoginVO currentUser(Long userId);

    /**
     * 刷新令牌换新的访问令牌
     *
     * <p>刷新令牌验签 + 类型校验 + 用户状态复核（禁用/删除的角色不能续命），
     * 成功后重新签发 access + refresh——每次刷新都换新的 refresh，
     * 旧的自然失效，这样令牌泄漏的影响窗口只有一次刷新周期。
     *
     * @param refreshToken 登录时下发的刷新令牌
     * @return 新的登录信息（含新 token / refreshToken）
     */
    LoginVO refresh(String refreshToken);

    /**
     * 用户分页查询<b>不在这里</b>
     *
     * <p>它已经迁到 {@code UserService#page}：认证域只负责"你是谁"，
     * 用户域负责"怎么管你"。一个 Service 里混进 CRUD，接口会越来越像杂物间。
     */
}
