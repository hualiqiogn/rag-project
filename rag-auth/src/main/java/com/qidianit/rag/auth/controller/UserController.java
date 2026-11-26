package com.qidianit.rag.auth.controller;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.auth.annotation.OperLog;
import com.qidianit.rag.auth.enums.OperTypeEnum;
import com.qidianit.rag.auth.dto.PasswordRequest;
import com.qidianit.rag.auth.dto.ProfileRequest;
import com.qidianit.rag.auth.dto.UserCreateRequest;
import com.qidianit.rag.auth.dto.UserUpdateRequest;
import com.qidianit.rag.auth.service.RoleService;
import com.qidianit.rag.auth.service.UserService;
import com.qidianit.rag.auth.vo.UserVO;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.result.R;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户管理接口
 *
 * <p>两类用户<b>共用同一组接口</b>，靠 {@code userType} 区分，不搞两套路径：
 * <ul>
 *   <li>{@code GET    /auth/users?userType=1}      后台管理用户列表（type=1）；</li>
 *   <li>{@code GET    /auth/users?userType=2}      前台注册用户列表（type=2）；</li>
 *   <li>{@code POST   /auth/users}                 新增后台用户（类型由服务端写死 1）；</li>
 *   <li>{@code GET    /auth/users/{id}}            详情（编辑回显）；</li>
 *   <li>{@code PUT    /auth/users/{id}}            编辑资料；</li>
 *   <li>{@code PUT    /auth/users/{id}/password}   管理员重置密码；</li>
 *   <li>{@code PUT    /auth/users/{id}/status}     启用 / 禁用；</li>
 *   <li>{@code DELETE /auth/users/{id}}            删除（逻辑删除）。</li>
 * </ul>
 *
 * <p>还有两条"本人视角"的接口，挂在 {@code /auth/me} 下：
 * 修改自己的资料、修改自己的密码。<b>本人接口不校验角色权限，只校验身份</b>——
 * 因为它作用的对象永远是 Token 里的那个 userId，不存在越权改别人的可能
 * （路径里根本没有别人的 id，这是最省事的防越权设计）。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/auth")
public class UserController {

    private final UserService userService;
    private final RoleService roleService;

    public UserController(UserService userService, RoleService roleService) {
        this.userService = userService;
        this.roleService = roleService;
    }

    // ------------------------------------------------------------------
    // 管理端
    // ------------------------------------------------------------------

    /**
     * 用户分页列表
     *
     * <p>{@code userType} 没有默认值：前端必须明确说清要看哪一类。
     * 给默认值 1 看着方便，实际会让"忘了传"变成"默默只显示一半数据"。
     */
    @GetMapping("/users")
    public R<PageResult<UserVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                      @RequestParam(defaultValue = "10") long pageSize,
                                      @RequestParam(required = false) Integer userType,
                                      @RequestParam(required = false) String keyword,
                                      @RequestHeader(value = "X-User-Id", required = false) Long operatorId) {
        return R.ok(userService.page(pageNum, pageSize, userType, keyword,
                requireOperator(operatorId)));
    }

    @GetMapping("/users/{id}")
    public R<UserVO> detail(@PathVariable Long id) {
        return R.ok(userService.detail(id));
    }

    @OperLog(value = "新增用户", businessType = OperTypeEnum.INSERT)
    @PostMapping("/users")
    public R<Long> create(@RequestBody @Valid UserCreateRequest req,
                          @RequestHeader(value = "X-User-Id", required = false) Long operatorId) {
        return R.ok(userService.create(req, requireOperator(operatorId)));
    }

    @OperLog(value = "修改用户", businessType = OperTypeEnum.UPDATE)
    @PutMapping("/users/{id}")
    public R<Void> update(@PathVariable Long id, @RequestBody @Valid UserUpdateRequest req,
                          @RequestHeader(value = "X-User-Id", required = false) Long operatorId) {
        userService.update(id, req, requireOperator(operatorId));
        return R.ok();
    }

    /**
     * 管理员重置密码
     *
     * <p>没有旧密码——管理员本来也不知道。这条能被滥用的前提是拿到了管理员 Token，
     * 所以真正的防线在网关鉴权，不在这个接口本身。
     */
    @OperLog(value = "重置密码", businessType = OperTypeEnum.UPDATE)
    @PutMapping("/users/{id}/password")
    public R<Void> resetPassword(@PathVariable Long id, @RequestBody @Valid PasswordRequest req,
                                 @RequestHeader(value = "X-User-Id", required = false) Long operatorId) {
        userService.resetPassword(id, req.getNewPassword(), requireOperator(operatorId));
        return R.ok();
    }

    @OperLog(value = "启停用户", businessType = OperTypeEnum.UPDATE)
    @PutMapping("/users/{id}/status")
    public R<Void> changeStatus(@PathVariable Long id, @RequestParam Integer status,
                                @RequestHeader(value = "X-User-Id", required = false) Long operatorId) {
        userService.changeStatus(id, status, requireOperator(operatorId));
        return R.ok();
    }

    @OperLog(value = "删除用户", businessType = OperTypeEnum.DELETE)
    @DeleteMapping("/users/{id}")
    public R<Void> remove(@PathVariable Long id,
                          @RequestHeader(value = "X-User-Id", required = false) Long operatorId) {
        userService.remove(id, requireOperator(operatorId));
        return R.ok();
    }

    // ------------------------------------------------------------------
    // 用户-角色（从 AuthController 迁过来：这属于用户域，不属于认证域）
    // ------------------------------------------------------------------

    /**
     * 用户当前被分配的角色 ID（分配角色弹窗回显）
     */
    @GetMapping("/users/{id}/roles")
    public R<List<Long>> userRoles(@PathVariable Long id) {
        return R.ok(roleService.roleIdsOfUser(id));
    }

    /**
     * 给用户分配角色（全删全插）
     *
     * <p>保存成功后<b>不立即生效</b>：用户手里的 JWT 里冻结着旧 roles，
     * 重新登录（或 Token 过期换新）才会走"查角色 → 签 Token"的链路。
     * 这是无状态鉴权的代价，也是"要不要在网关里实时查库"的经典讨论题。
     *
     * <p>前台注册用户调这条会被拒绝——他们的角色由注册流程绑定，不手工分配。
     */
    @OperLog(value = "分配角色", businessType = OperTypeEnum.UPDATE)
    @PutMapping("/users/{id}/roles")
    public R<Void> assignUserRoles(@PathVariable Long id, @RequestBody List<Long> roleIds) {
        roleService.assignRolesToUser(id, roleIds);
        return R.ok();
    }

    // ------------------------------------------------------------------
    // 本人视角
    // ------------------------------------------------------------------

    /**
     * 修改本人资料
     *
     * <p>注意路径里没有 id：目标永远是 Token 里的那个用户。
     * 只要接口形状长成 {@code /auth/me/xxx}，就越权不了——
     * 这比"传了 id 再在方法里比对"要安全得多，因为没法忘。
     */
    @PutMapping("/me/profile")
    public R<Void> updateProfile(@RequestBody @Valid ProfileRequest req,
                                 @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        userService.updateProfile(requireOperator(userId), req);
        return R.ok();
    }

    @OperLog(value = "修改本人密码", businessType = OperTypeEnum.UPDATE)
    @PutMapping("/me/password")
    public R<Void> changeOwnPassword(@RequestBody @Valid PasswordRequest req,
                                     @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        userService.changeOwnPassword(requireOperator(userId), req);
        return R.ok();
    }

    /**
     * 操作人必须来自网关验签后写入的 {@code X-User-Id}
     *
     * <p>直接访问 8081 绕过网关时这个头不存在，请求在这里就被拒——
     * 内部信任头必须配合"服务不对外暴露"才有意义，这也是生产环境
     * rag-auth 不映射宿主机端口的原因。
     */
    private Long requireOperator(Long operatorId) {
        if (operatorId == null) {
            throw new BizException(401, "未登录或令牌缺失");
        }
        return operatorId;
    }
}
