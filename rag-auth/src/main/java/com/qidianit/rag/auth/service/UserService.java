package com.qidianit.rag.auth.service;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.auth.dto.PasswordRequest;
import com.qidianit.rag.auth.dto.ProfileRequest;
import com.qidianit.rag.auth.dto.RegisterRequest;
import com.qidianit.rag.auth.dto.UserCreateRequest;
import com.qidianit.rag.auth.dto.UserUpdateRequest;
import com.qidianit.rag.auth.vo.UserVO;

/**
 * 用户管理服务契约
 *
 * <p>本项目把「用户」分成两类，共用一张表、一个登录接口，靠 {@code user_type} 隔离：
 * <table border="1">
 *   <caption>两类用户的差异</caption>
 *   <tr><th>维度</th><th>后台管理用户（type=1）</th><th>前台注册用户（type=2）</th></tr>
 *   <tr><td>创建入口</td><td>{@link #create}（需 sys:user:add）</td><td>{@link #register}（免登录）</td></tr>
 *   <tr><td>部门</td><td>必填</td><td>为空</td></tr>
 *   <tr><td>角色</td><td>管理员分配</td><td>系统自动绑 USER</td></tr>
 *   <tr><td>登录后</td><td>进后台，菜单树非空</td><td>进 AI 助手，菜单树为空</td></tr>
 * </table>
 *
 * <p><b>为什么两类用户不拆两张表</b>：认证链路（BCrypt、失败锁定、JWT 签发）
 * 完全一致，差异只在归属和权限；而权限已经由 RBAC 角色解决。拆表之后所有以
 * {@code user_id} 为外键的业务表（会话、收藏、知识库订阅……）都得变成
 * "两列外键 + 一列类型"，任何按用户查询的地方都要先判断类型，成本远大于收益。
 *
 * <p>Controller 只依赖本接口，不 import 实现类。
 *
 * @author 戴着假发的程序员
 */
public interface UserService {

    /**
     * 用户分页列表
     *
     * @param userType 1 后台管理用户 / 2 前台注册用户；<b>由后端校验并强制用于 where 条件</b>，
     *                 不是给前端随便填的筛选器（传 1 就只看得到后台账号）
     * @param keyword  模糊匹配账号或昵称，为空则不过滤
     * @param operatorId 当前操作者主键，用于按角色的 dataScope 过滤可见范围
     */
    PageResult<UserVO> page(long pageNum, long pageSize, Integer userType, String keyword,
                            Long operatorId);

    /**
     * 用户详情（编辑回显）
     */
    UserVO detail(Long id);

    /**
     * 后台新增用户：类型固定为 1（后台管理用户）
     *
     * @param operatorId 当前操作人，写入 create_by
     * @return 新用户主键
     */
    Long create(UserCreateRequest req, Long operatorId);

    /**
     * 编辑用户资料
     *
     * <p>不接受账号名、密码、类型——这三样都不属于"资料"。
     * 对前台用户（type=2），部门与角色字段会被忽略（跨类型操作一律拦截）。
     */
    void update(Long id, UserUpdateRequest req, Long operatorId);

    /**
     * 管理员重置密码（不需要旧密码，但需要 sys:user:resetPwd 权限）
     *
     * <p>重置成功会同时清零失败计数、解除锁定——否则"密码已重置但账号还锁着"，
     * 用户依然进不来，运营会以为是密码没生效。
     */
    void resetPassword(Long id, String newPassword, Long operatorId);

    /**
     * 启用/禁用账号
     *
     * <p>三条红线：不能禁用自己、不能禁用超级管理员、状态值只能是 0 或 1。
     */
    void changeStatus(Long id, Integer status, Long operatorId);

    /**
     * 删除用户（逻辑删除，同时清理角色关联）
     *
     * <p>不能删除自己、不能删除超级管理员。
     */
    void remove(Long id, Long operatorId);

    /**
     * 前台自助注册
     *
     * <p>类型硬编码为 2，角色硬编码为 USER，<b>请求体里没有也不可能有这两个字段</b>。
     * 注册成功后不直接发 Token：让用户自己登录一次，顺便验证密码记对了没有。
     *
     * @return 新用户信息（不含密码）
     */
    UserVO register(RegisterRequest req);

    /**
     * 修改本人资料（前台用户中心）
     *
     * <p>只能改昵称、邮箱、手机号、性别、头像——决定"能干什么"的字段不在这里。
     */
    void updateProfile(Long userId, ProfileRequest req);

    /**
     * 修改本人密码
     *
     * <p>必须校验旧密码：否则 Token 被盗后，攻击者第一件事就是改密码把主人踢出去。
     */
    void changeOwnPassword(Long userId, PasswordRequest req);
}
