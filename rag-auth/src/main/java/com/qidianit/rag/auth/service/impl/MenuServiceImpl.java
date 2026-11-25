package com.qidianit.rag.auth.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.qidianit.rag.auth.dto.MenuRequest;
import com.qidianit.rag.auth.entity.SysMenu;
import com.qidianit.rag.auth.mapper.SysMenuMapper;
import com.qidianit.rag.auth.mapper.SysRoleMapper;
import com.qidianit.rag.auth.service.MenuService;
import com.qidianit.rag.auth.vo.MenuTreeVO;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 菜单管理服务实现
 *
 * <p>五条硬约束见 {@link MenuService} 接口注释，这里只补充两处实现层面的坑：
 * <ul>
 *   <li><b>更新要用 UpdateWrapper 而不是 updateById</b>——MyBatis-Plus 默认字段策略是
 *       {@code NOT_NULL}，{@code updateById} 会静默跳过值为 null 的字段。
 *       把一条 C 菜单改成 F 按钮时，{@code path} 需要被清空，用 updateById 改不掉，
 *       接口返回成功、数据库里还留着旧值，是最难查的那种"看起来成功了"的 bug。</li>
 *   <li><b>成环检查靠向上溯源</b>——菜单树没有数据库层的外键约束，
 *       A 的父是 B、B 的父是 A 这种数据完全能写进去，
 *       然后在递归组装树的时候抛 StackOverflowError。必须在写入口拦住。</li>
 * </ul>
 *
 * @author 戴着假发的程序员
 */
@Service
public class MenuServiceImpl implements MenuService {

    private static final Logger log = LoggerFactory.getLogger(MenuServiceImpl.class);

    /** 菜单管理自身的权限标识：删掉它，后台就再也进不去菜单管理了（系统自锁） */
    private static final String MENU_LIST_PERMS = "sys:menu:list";

    /** 向上溯源的最大步数：防数据异常导致死循环 */
    private static final int MAX_DEPTH = 20;

    private static final String TYPE_DIR = "M";
    private static final String TYPE_MENU = "C";
    private static final String TYPE_BUTTON = "F";

    private final SysMenuMapper menuMapper;
    private final SysRoleMapper roleMapper;

    public MenuServiceImpl(SysMenuMapper menuMapper, SysRoleMapper roleMapper) {
        this.menuMapper = menuMapper;
        this.roleMapper = roleMapper;
    }

    @Override
    public List<MenuTreeVO> menuTree() {
        return buildTree(menuMapper.selectAllMenus());
    }

    @Override
    public MenuTreeVO createMenu(MenuRequest req, Long opUserId) {
        validateParent(req.getParentId(), null);

        SysMenu menu = new SysMenu();
        menu.setParentId(req.getParentId());
        menu.setMenuName(req.getMenuName().trim());
        menu.setMenuType(req.getMenuType());
        applyTypeRules(menu, req, null);

        menu.setSort(req.getSort() == null ? 0 : req.getSort());
        menu.setStatus(req.getStatus() == null ? 0 : req.getStatus());
        menu.setRemark(req.getRemark());
        menu.setCreateBy(opUserId);
        menuMapper.insert(menu);

        log.info("新增菜单 id={} name={} type={} perms={} op={}",
                menu.getId(), menu.getMenuName(), menu.getMenuType(), menu.getPerms(), opUserId);
        return toVO(menu, 0L);
    }

    @Override
    public MenuTreeVO updateMenu(Long id, MenuRequest req, Long opUserId) {
        SysMenu origin = requireMenu(id);
        validateParent(req.getParentId(), id);

        // 目录/菜单 → 按钮：原来的子节点会挂在一个按钮下面，语义上就说不通了
        if (TYPE_BUTTON.equals(req.getMenuType()) && menuMapper.countChildren(id) > 0) {
            throw new BizException(400, "该菜单下还有子节点，不能改成按钮类型，请先删除子菜单");
        }

        SysMenu menu = new SysMenu();
        menu.setParentId(req.getParentId());
        menu.setMenuName(req.getMenuName().trim());
        menu.setMenuType(req.getMenuType());
        applyTypeRules(menu, req, id);

        menu.setSort(req.getSort() == null ? origin.getSort() : req.getSort());
        menu.setStatus(req.getStatus() == null ? origin.getStatus() : req.getStatus());
        menu.setRemark(req.getRemark());

        // 显式 set 每一个字段（含 null）：见类注释第 1 条，
        // updateById 的 NOT_NULL 策略会让"把 path 改回空"这类操作静默失效
        LambdaUpdateWrapper<SysMenu> uw = new LambdaUpdateWrapper<SysMenu>()
                .eq(SysMenu::getId, id)
                .set(SysMenu::getParentId, menu.getParentId())
                .set(SysMenu::getMenuName, menu.getMenuName())
                .set(SysMenu::getMenuType, menu.getMenuType())
                .set(SysMenu::getPath, menu.getPath())
                .set(SysMenu::getComponent, menu.getComponent())
                .set(SysMenu::getPerms, menu.getPerms())
                .set(SysMenu::getIcon, menu.getIcon())
                .set(SysMenu::getSort, menu.getSort())
                .set(SysMenu::getVisible, menu.getVisible())
                .set(SysMenu::getStatus, menu.getStatus())
                .set(SysMenu::getRemark, menu.getRemark())
                .set(SysMenu::getUpdateBy, opUserId);
        menuMapper.update(null, uw);

        log.info("修改菜单 id={} name={} type={} perms={} op={}",
                id, menu.getMenuName(), menu.getMenuType(), menu.getPerms(), opUserId);
        return toVO(menu, 0L);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteMenu(Long id) {
        SysMenu menu = requireMenu(id);

        // 自锁保护：删掉菜单管理这个页面，管理员就再也点不进来了，
        // 只能直连数据库改数据。防呆的意义就在这种"能删但删了就回不来"的地方。
        if (MENU_LIST_PERMS.equals(menu.getPerms())) {
            throw new BizException(400, "「菜单管理」是系统自锁入口，不允许删除");
        }

        long children = menuMapper.countChildren(id);
        if (children > 0) {
            throw new BizException(400, "该菜单下还有 " + children + " 个子菜单，请先删除子菜单");
        }

        menuMapper.deleteById(id);                 // 逻辑删除 sys_menu
        int cleared = roleMapper.deleteRoleMenusByMenuId(id);  // 物理清理授权关联
        log.info("删除菜单 id={} name={} 同步清理角色授权 {} 条", id, menu.getMenuName(), cleared);
    }

    // ------------------------------------------------------------------
    // 校验
    // ------------------------------------------------------------------

    private SysMenu requireMenu(Long id) {
        SysMenu menu = menuMapper.selectById(id);
        if (menu == null) {
            throw new BizException(404, "菜单不存在或已被删除");
        }
        return menu;
    }

    /**
     * 校验上级菜单
     *
     * @param parentId 目标父节点，0 表示顶级
     * @param selfId   修改时传自己的 ID（新增传 null）
     */
    private void validateParent(Long parentId, Long selfId) {
        if (parentId == null || parentId == 0L) {
            return;
        }
        SysMenu parent = menuMapper.selectById(parentId);
        if (parent == null) {
            throw new BizException(400, "上级菜单不存在或已被删除");
        }
        if (TYPE_BUTTON.equals(parent.getMenuType())) {
            throw new BizException(400, "按钮节点不能作为上级菜单");
        }
        if (selfId != null) {
            checkNotSelfOrDescendant(selfId, parentId);
        }
    }

    /**
     * 防环：从目标父节点沿 parentId 向上溯源，如果撞到自己，说明目标父节点是自己的子孙
     *
     * <p>为什么不用递归查子孙再判断：向上溯源最多走树的高度（几层），
     * 向下查子孙要走完整棵子树。方向不同，代价差一个数量级。
     */
    private void checkNotSelfOrDescendant(Long selfId, Long targetParentId) {
        Long cursor = targetParentId;
        int depth = 0;
        while (cursor != null && cursor != 0L) {
            if (cursor.equals(selfId)) {
                throw new BizException(400, "上级菜单不能是自己或自己的子菜单，否则菜单树会成环");
            }
            if (++depth > MAX_DEPTH) {
                throw new BizException(400, "菜单层级超过 " + MAX_DEPTH + " 层，请检查数据是否异常");
            }
            SysMenu node = menuMapper.selectById(cursor);
            cursor = (node == null) ? 0L : node.getParentId();
        }
    }

    /**
     * 按类型规整字段 + 唯一性校验
     *
     * <p>三种类型对字段的要求完全不同，所以"哪个字段必填"这件事没法写在 DTO 注解上
     * （注解不知道用户选的是 M 还是 F），只能在这里按类型分支处理。
     *
     * @param excludeId 修改时排除自己，新增传 null
     */
    private void applyTypeRules(SysMenu menu, MenuRequest req, Long excludeId) {
        String perms = trimToNull(req.getPerms());
        String path = trimToNull(req.getPath());

        if (TYPE_BUTTON.equals(req.getMenuType())) {
            if (perms == null) {
                // 按钮的唯一意义就是提供 perms，没有 perms 的按钮勾了也没用
                throw new BizException(400, "按钮节点必须填写权限标识，如 sys:menu:add");
            }
            // 按钮在界面上没有位置，这三项一律清空，避免脏数据混进侧边栏渲染
            menu.setPath(null);
            menu.setComponent(null);
            menu.setIcon(null);
            menu.setVisible(1);
        } else {
            if (path == null) {
                throw new BizException(400, "目录 / 菜单必须填写路由地址");
            }
            if (!path.startsWith("/")) {
                throw new BizException(400, "路由地址必须以 / 开头，例如 /admin/menu");
            }
            menu.setPath(path);
            menu.setComponent(trimToNull(req.getComponent()));
            menu.setIcon(trimToNull(req.getIcon()));
            menu.setVisible(req.getVisible() == null ? 0 : req.getVisible());
        }
        menu.setPerms(perms);

        // 唯一性校验：都只在值非空时做（目录可以没有 perms，但不能两个菜单抢同一个）
        if (perms != null && menuMapper.countByPerms(perms, excludeId) > 0) {
            throw new BizException(400, "权限标识 " + perms + " 已被其他菜单占用");
        }
        if (path != null && menuMapper.countByPath(path, excludeId) > 0) {
            throw new BizException(400, "路由地址 " + path + " 已被其他菜单占用");
        }
    }

    private static String trimToNull(String s) {
        return StringUtils.hasText(s) ? s.trim() : null;
    }

    // ------------------------------------------------------------------
    // 组装
    // ------------------------------------------------------------------

    /**
     * 平铺 → 树
     *
     * <p><b>孤儿节点处理</b>：如果某条菜单的 parentId 指向的父节点已被删除（父节点逻辑删除了
     * 但子节点没跟着删，属于脏数据），这里会把它挂到顶层。挂顶层至少还能在页面上看见、
     * 还能改回来；直接丢掉的话，这条菜单就永远"消失"在数据库里了。
     *
     * <p>用 LinkedHashMap 保持 SQL 里的排序（父ID → 排序号 → 主键），
     * 换成 HashMap 的话树的同级顺序会变成随机，排序字段就白配了。
     */
    private List<MenuTreeVO> buildTree(List<MenuTreeVO> all) {
        Map<Long, MenuTreeVO> nodeMap = new LinkedHashMap<>();
        for (MenuTreeVO node : all) {
            nodeMap.put(node.getId(), node);
        }

        List<MenuTreeVO> roots = new ArrayList<>();
        for (MenuTreeVO node : nodeMap.values()) {
            MenuTreeVO parent = node.getParentId() == null ? null : nodeMap.get(node.getParentId());
            if (parent == null || node.getParentId() == 0L) {
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }
        return roots;
    }

    private MenuTreeVO toVO(SysMenu m, Long roleCount) {
        MenuTreeVO vo = new MenuTreeVO();
        vo.setId(m.getId());
        vo.setParentId(m.getParentId());
        vo.setMenuName(m.getMenuName());
        vo.setMenuType(m.getMenuType());
        vo.setPath(m.getPath());
        vo.setComponent(m.getComponent());
        vo.setPerms(m.getPerms());
        vo.setIcon(m.getIcon());
        vo.setSort(m.getSort());
        vo.setVisible(m.getVisible());
        vo.setStatus(m.getStatus());
        vo.setRemark(m.getRemark());
        vo.setRoleCount(roleCount);
        return vo;
    }
}
