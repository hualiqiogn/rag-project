package com.qidianit.rag.auth.controller;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.auth.annotation.OperLog;
import com.qidianit.rag.auth.enums.OperTypeEnum;
import com.qidianit.rag.auth.dto.RoleRequest;
import com.qidianit.rag.auth.service.RoleService;
import com.qidianit.rag.auth.vo.RoleVO;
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
 * 角色管理接口
 *
 * <p>六条接口的分工：
 * <ul>
 *   <li>{@code GET    /auth/roles}            —— 角色分页列表（带用户数）；</li>
 *   <li>{@code GET    /auth/roles/enabled}    —— 下拉数据源（用户分配角色弹窗）；</li>
 *   <li>{@code POST   /auth/roles}            —— 新增；</li>
 *   <li>{@code PUT    /auth/roles/{id}}       —— 修改（roleKey 不可改）；</li>
 *   <li>{@code DELETE /auth/roles/{id}}       —— 删除（有用户/超管 拒绝）；</li>
 *   <li>{@code GET/PUT /auth/roles/{id}/menus}—— 角色授权的回显与保存。</li>
 * </ul>
 *
 * <p>分配菜单弹窗要用的菜单树在 {@code MenuController}（{@code GET /auth/menus}），
 * 不在这里——菜单树不属于任何一个角色，放在菜单资源下更合理。
 *
 * <p>权限点校验现阶段由"前端按钮 v-if + 路由守卫"承担（perms 见 sys_menu），
 * 后端注解级鉴权（@PreAuthorize）留在阶段 9 的系统管理课补——课上明说这个取舍：
 * 教学项目先跑通链路，生产项目必须后端兜底。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/auth")
public class RoleController {

    private final RoleService roleService;

    public RoleController(RoleService roleService) {
        this.roleService = roleService;
    }

    @GetMapping("/roles")
    public R<PageResult<RoleVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                      @RequestParam(defaultValue = "10") long pageSize,
                                      @RequestParam(required = false) String keyword) {
        return R.ok(roleService.pageRoles(pageNum, pageSize, keyword));
    }

    /**
     * 启用中的角色列表（下拉框用，不分页）
     *
     * <p>路径用字面量 {@code enabled} 而不是 {@code /roles/{id}} 的值——
     * Spring 会优先匹配字面量路径，不用担心的同时，也别把语义混进 ID 里。
     */
    @GetMapping("/roles/enabled")
    public R<List<RoleVO>> enabled() {
        return R.ok(roleService.listEnabledRoles());
    }

    /**
     * 新增角色
     *
     * <p>{@code X-User-Id} 由网关验签后写入，仅用作 create_by 记录痕迹；
     * 直接访问 8081 绕过网关时拿不到该头，操作会被拒绝。
     */
    @OperLog(value = "新增角色", businessType = OperTypeEnum.INSERT)
    @PostMapping("/roles")
    public R<RoleVO> create(@RequestBody @Valid RoleRequest req,
                            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        if (userId == null) {
            throw new BizException(401, "未登录或令牌缺失");
        }
        return R.ok(roleService.createRole(req, userId));
    }

    @OperLog(value = "修改角色", businessType = OperTypeEnum.UPDATE)
    @PutMapping("/roles/{id}")
    public R<RoleVO> update(@PathVariable Long id,
                            @RequestBody @Valid RoleRequest req,
                            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        if (userId == null) {
            throw new BizException(401, "未登录或令牌缺失");
        }
        return R.ok(roleService.updateRole(id, req, userId));
    }

    @OperLog(value = "删除角色", businessType = OperTypeEnum.DELETE)
    @DeleteMapping("/roles/{id}")
    public R<Void> delete(@PathVariable Long id) {
        roleService.deleteRole(id);
        return R.ok();
    }

    @GetMapping("/roles/{id}/menus")
    public R<List<Long>> roleMenus(@PathVariable Long id) {
        return R.ok(roleService.roleMenuIds(id));
    }

    /**
     * 给角色分配菜单
     *
     * <p>请求体是<b>全量</b>勾选结果（含半选父节点），后端全删全插。
     * 不做"增量 diff"——diff 逻辑写在前端或后端都容易漏场景，
     * 关联表数据量小，全删全插最简单也最不容易错。
     */
    @OperLog(value = "分配菜单", businessType = OperTypeEnum.UPDATE)
    @PutMapping("/roles/{id}/menus")
    public R<Void> assignMenus(@PathVariable Long id, @RequestBody List<Long> menuIds) {
        roleService.assignMenus(id, menuIds);
        return R.ok();
    }
}
