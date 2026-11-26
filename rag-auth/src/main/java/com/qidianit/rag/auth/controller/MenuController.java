package com.qidianit.rag.auth.controller;

import com.qidianit.rag.auth.annotation.OperLog;
import com.qidianit.rag.auth.enums.OperTypeEnum;
import com.qidianit.rag.auth.dto.MenuRequest;
import com.qidianit.rag.auth.service.MenuService;
import com.qidianit.rag.auth.vo.MenuTreeVO;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 菜单管理接口
 *
 * <p>四条接口：
 * <ul>
 *   <li>{@code GET    /auth/menus}      —— 全量菜单树（管理页表格 + 角色授权弹窗共用）；</li>
 *   <li>{@code POST   /auth/menus}      —— 新增；</li>
 *   <li>{@code PUT    /auth/menus/{id}} —— 修改；</li>
 *   <li>{@code DELETE /auth/menus/{id}} —— 删除（有子节点 / 菜单管理自身 拒绝）。</li>
 * </ul>
 *
 * <p><b>为什么只有一棵树</b>：菜单管理页要全部字段，角色授权弹窗只要 id 和名称——
 * 看起来需求不同，但取值来源完全一样。与其维护两个接口、两个 VO、
 * 两处"停用菜单要不要显示"的过滤逻辑，不如让两边共用同一棵树，
 * 授权弹窗只是不使用多余字段而已。<b>合并的前提是数据来源一致</b>，
 * 一旦哪天需要"授权弹窗只看启用菜单"，再拆也不迟。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/auth/menus")
public class MenuController {

    private final MenuService menuService;

    public MenuController(MenuService menuService) {
        this.menuService = menuService;
    }

    @GetMapping
    public R<List<MenuTreeVO>> tree() {
        return R.ok(menuService.menuTree());
    }

    /**
     * 新增菜单
     *
     * <p>{@code X-User-Id} 由网关验签后写入，仅用作 create_by 记录痕迹；
     * 直接访问 8081 绕过网关时拿不到该头，操作会被拒绝。
     */
    @OperLog(value = "新增菜单", businessType = OperTypeEnum.INSERT)
    @PostMapping
    public R<MenuTreeVO> create(@RequestBody @Valid MenuRequest req,
                                @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        if (userId == null) {
            throw new BizException(401, "未登录或令牌缺失");
        }
        return R.ok(menuService.createMenu(req, userId));
    }

    @OperLog(value = "修改菜单", businessType = OperTypeEnum.UPDATE)
    @PutMapping("/{id}")
    public R<MenuTreeVO> update(@PathVariable Long id,
                                @RequestBody @Valid MenuRequest req,
                                @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        if (userId == null) {
            throw new BizException(401, "未登录或令牌缺失");
        }
        return R.ok(menuService.updateMenu(id, req, userId));
    }

    @OperLog(value = "删除菜单", businessType = OperTypeEnum.DELETE)
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        menuService.deleteMenu(id);
        return R.ok();
    }
}
