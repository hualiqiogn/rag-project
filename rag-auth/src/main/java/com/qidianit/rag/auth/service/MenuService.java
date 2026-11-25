package com.qidianit.rag.auth.service;

import com.qidianit.rag.auth.dto.MenuRequest;
import com.qidianit.rag.auth.vo.MenuTreeVO;

import java.util.List;

/**
 * 菜单管理服务契约
 *
 * <p>菜单表是 RBAC 里<b>唯一一张既是"数据"又是"界面结构"的表</b>：
 * 它既决定侧边栏长什么样，又通过 perms 决定按钮显不显示。
 * 所以这个服务的每条写入路径都带着一组硬约束：
 * <ol>
 *   <li><b>不能成环</b>——上级菜单不能是自己或自己的子孙；</li>
 *   <li><b>有子节点不能删</b>——不做级联删除，强制自底向上清理；</li>
 *   <li><b>有子节点不能改成按钮</b>——否则子菜单会挂在按钮下面；</li>
 *   <li><b>perms / path 全局唯一</b>——重复会让一个权限点控制两个按钮；</li>
 *   <li><b>菜单管理自己不能被删</b>——删完就再也进不来了，系统自锁。</li>
 * </ol>
 *
 * @author 戴着假发的程序员
 */
public interface MenuService {

    /**
     * 全量菜单树（菜单管理页的树形表格数据源）
     *
     * <p>包含按钮（F）与停用（status=1）的节点——管理页必须看得见全部，
     * 否则"停用一次就再也改不回来"。这与登录侧只下发可见菜单是两件事。
     */
    List<MenuTreeVO> menuTree();

    /**
     * 新增菜单
     *
     * @param opUserId 操作人，写入 create_by
     * @return 新建后的节点（roleCount 恒为 0）
     */
    MenuTreeVO createMenu(MenuRequest req, Long opUserId);

    /**
     * 修改菜单
     *
     * <p>类型可以改，但从目录/菜单改成按钮时要求它已经没有子节点。
     *
     * @param opUserId 操作人，写入 update_by
     */
    MenuTreeVO updateMenu(Long id, MenuRequest req, Long opUserId);

    /**
     * 删除菜单（逻辑删除）
     *
     * <p>有子节点直接拒绝；删除成功时同步物理清理 {@code sys_role_menu}，
     * 不留指向已删菜单的孤儿授权记录。
     */
    void deleteMenu(Long id);
}
