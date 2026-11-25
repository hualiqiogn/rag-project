package com.qidianit.rag.auth.service;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.auth.dto.RoleRequest;
import com.qidianit.rag.auth.vo.RoleVO;

import java.util.List;

/**
 * 角色服务契约
 *
 * <p>角色管理是 RBAC 里唯一"动权限数据"的功能，三条业务红线都在这个接口里：
 * <ol>
 *   <li><b>roleKey 创建后不可改</b>（实现里直接忽略请求中的 roleKey）；</li>
 *   <li><b>有用户的角色不能删</b>（先断开用户，才能删角色）；</li>
 *   <li><b>超级管理员不可删</b>（删了它，系统就没有能管理权限的账号了）。</li>
 * </ol>
 *
 * @author 戴着假发的程序员
 */
public interface RoleService {

    /**
     * 分页查角色列表（附带每个角色的用户数）
     *
     * @param keyword 模糊匹配角色名或角色标识，为空则不过滤
     */
    PageResult<RoleVO> pageRoles(long pageNum, long pageSize, String keyword);

    /**
     * 新增角色
     *
     * @param req      角色信息（roleKey 会做唯一性校验）
     * @param opUserId 操作人，写入 create_by
     * @return 新建后的角色（含 ID）
     */
    RoleVO createRole(RoleRequest req, Long opUserId);

    /**
     * 修改角色
     *
     * <p>roleKey 不可修改；超级管理员（种子角色）不允许被停用。
     *
     * @param opUserId 操作人，写入 update_by
     */
    RoleVO updateRole(Long id, RoleRequest req, Long opUserId);

    /**
     * 删除角色（逻辑删除）
     *
     * <p>角色下还挂着用户时抛出业务异常，要求先转移用户；
     * 删除成功的同时物理清理 sys_role_menu 关联。
     */
    void deleteRole(Long id);

    /**
     * 查角色已授权的菜单 ID 集合（弹窗回显）
     */
    List<Long> roleMenuIds(Long roleId);

    /**
     * 给角色分配菜单（全删全插，一个事务）
     *
     * @param menuIds 全量勾选结果（含半选父节点）；空列表 = 清空该角色的所有菜单
     */
    void assignMenus(Long roleId, List<Long> menuIds);

    /**
     * 全部启用中的角色（用户分配角色弹窗的下拉数据源）
     */
    List<RoleVO> listEnabledRoles();

    /**
     * 查用户当前被分配的角色 ID 集合（弹窗回显）
     */
    List<Long> roleIdsOfUser(Long userId);

    /**
     * 给用户分配角色（全删全插，一个事务）
     */
    void assignRolesToUser(Long userId, List<Long> roleIds);
}
