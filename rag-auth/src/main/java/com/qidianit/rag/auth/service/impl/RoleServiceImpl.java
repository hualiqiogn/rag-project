package com.qidianit.rag.auth.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.auth.dto.RoleRequest;
import com.qidianit.rag.auth.entity.SysRole;
import com.qidianit.rag.auth.entity.SysUser;
import com.qidianit.rag.auth.mapper.SysRoleMapper;
import com.qidianit.rag.auth.mapper.SysUserMapper;
import com.qidianit.rag.auth.service.RoleService;
import com.qidianit.rag.auth.vo.RoleVO;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 角色服务实现
 *
 * <p>三条红线（对应接口 javadoc）：roleKey 不可改、有用户的角色不能删、
 * 超级管理员不可删。中间表操作全部"先全删、再全插"，并靠同一个事务保证
 * 不出现"删了旧的、新的没插进去"的中间态。
 *
 * @author 戴着假发的程序员
 */
@Service
public class RoleServiceImpl implements RoleService {

    private static final Logger log = LoggerFactory.getLogger(RoleServiceImpl.class);

    /** 超级管理员是系统的"最后一道后门"，任何情况下不允许删除 */
    private static final long SUPER_ADMIN_ID = 1L;
    private static final String SUPER_ADMIN_KEY = "ADMIN";

    private final SysRoleMapper roleMapper;
    private final SysUserMapper userMapper;

    public RoleServiceImpl(SysRoleMapper roleMapper, SysUserMapper userMapper) {
        this.roleMapper = roleMapper;
        this.userMapper = userMapper;
    }

    @Override
    public PageResult<RoleVO> pageRoles(long pageNum, long pageSize, String keyword) {
        String kw = StringUtils.hasText(keyword) ? keyword.trim() : null;
        Page<RoleVO> page = roleMapper.selectRolePage(new Page<>(pageNum, pageSize), kw);
        return new PageResult<>(page.getCurrent(), page.getSize(), page.getTotal(), page.getRecords());
    }

    @Override
    public RoleVO createRole(RoleRequest req, Long opUserId) {
        checkRoleKeyUnique(req.getRoleKey(), null);

        SysRole role = new SysRole();
        role.setRoleName(req.getRoleName().trim());
        role.setRoleKey(req.getRoleKey().trim());
        role.setDataScope(req.getDataScope() == null ? 3 : req.getDataScope());
        role.setSort(req.getSort() == null ? 0 : req.getSort());
        role.setStatus(req.getStatus() == null ? 0 : req.getStatus());
        role.setRemark(req.getRemark());
        role.setCreateBy(opUserId);
        roleMapper.insert(role);

        log.info("新增角色 id={} roleName={} roleKey={} op={}", role.getId(), role.getRoleName(), role.getRoleKey(), opUserId);
        return toVO(role, 0L);
    }

    @Override
    public RoleVO updateRole(Long id, RoleRequest req, Long opUserId) {
        SysRole role = requireRole(id);

        // roleKey 创建后不可改：实现层面直接忽略请求里的值，
        // 前端置灰只是体验，后端忽略才是保证（绕过页面直接调接口也改不了）
        req.setRoleKey(role.getRoleKey());

        role.setRoleName(req.getRoleName().trim());
        role.setDataScope(req.getDataScope() == null ? role.getDataScope() : req.getDataScope());
        role.setSort(req.getSort() == null ? role.getSort() : req.getSort());
        role.setStatus(req.getStatus() == null ? role.getStatus() : req.getStatus());
        role.setRemark(req.getRemark());
        role.setUpdateBy(opUserId);
        roleMapper.updateById(role);

        log.info("修改角色 id={} roleName={} status={} op={}", id, role.getRoleName(), role.getStatus(), opUserId);
        return toVO(role, roleMapper.countUsersByRoleId(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteRole(Long id) {
        SysRole role = requireRole(id);

        if (id == SUPER_ADMIN_ID || SUPER_ADMIN_KEY.equals(role.getRoleKey())) {
            throw new BizException(400, "超级管理员角色不允许删除");
        }

        long users = roleMapper.countUsersByRoleId(id);
        if (users > 0) {
            // 不做"连人一起删"的级联：删角色的人未必知道影响多少账号，
            // 让操作者先把用户转移走，是刻意的流程摩擦
            throw new BizException(400, "该角色下还有 " + users + " 个用户，请先在用户管理中转移后再删除");
        }

        roleMapper.deleteById(id);          // 逻辑删除 sys_role
        roleMapper.deleteRoleMenusByRoleId(id); // 物理清理授权关联，不留垃圾数据
        log.info("删除角色 id={} roleName={} op=system", id, role.getRoleName());
    }

    @Override
    public List<Long> roleMenuIds(Long roleId) {
        requireRole(roleId);
        return roleMapper.selectMenuIdsByRoleId(roleId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void assignMenus(Long roleId, List<Long> menuIds) {
        requireRole(roleId);
        roleMapper.deleteRoleMenusByRoleId(roleId);
        if (menuIds != null && !menuIds.isEmpty()) {
            roleMapper.insertRoleMenus(roleId, menuIds);
        }
        log.info("角色授权变更 roleId={} menuIds={} 条", roleId, menuIds == null ? 0 : menuIds.size());
    }

    @Override
    public List<RoleVO> listEnabledRoles() {
        List<SysRole> roles = roleMapper.selectList(new LambdaQueryWrapper<SysRole>()
                .eq(SysRole::getStatus, 0)
                .orderByAsc(SysRole::getSort)
                .orderByAsc(SysRole::getId));
        return roles.stream().map(r -> toVO(r, null)).toList();
    }

    @Override
    public List<Long> roleIdsOfUser(Long userId) {
        requireUser(userId);
        return userMapper.selectRoleIdsByUserId(userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void assignRolesToUser(Long userId, List<Long> roleIds) {
        SysUser user = requireUser(userId);

        // 【跨类型拦截】前台注册用户的角色是注册时由系统绑定的 USER，
        // 不允许后台手工改。放开的后果很直接：管理员（或拿到管理员 Token 的人）
        // 给一个前台账号挂上 ADMIN，这个账号下次登录就进后台了。
        // 用户类型的边界必须在服务端守住，不能只靠前端不显示按钮。
        if (user.getUserType() != null && user.getUserType() == 2) {
            throw new BizException(400, "前台注册用户的角色由系统维护，不能手工分配");
        }

        if (roleIds == null || roleIds.isEmpty()) {
            // 一个角色都不挂的用户登录时会撞上"角色为空"关卡，这里直接拦住
            throw new BizException(400, "至少分配一个角色，否则用户将无法登录");
        }
        userMapper.deleteUserRolesByUserId(userId);
        userMapper.insertUserRoles(userId, roleIds);
        log.info("用户角色变更 userId={} roleIds={}", userId, roleIds);
    }

    // ------------------------------------------------------------------
    // 校验与组装
    // ------------------------------------------------------------------

    private SysRole requireRole(Long id) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) {
            throw new BizException(404, "角色不存在或已被删除");
        }
        return role;
    }

    private SysUser requireUser(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(404, "用户不存在或已被删除");
        }
        return user;
    }

    private void checkRoleKeyUnique(String roleKey, Long excludeId) {
        Long count = roleMapper.selectCount(new LambdaQueryWrapper<SysRole>()
                .eq(SysRole::getRoleKey, roleKey)
                .ne(excludeId != null, SysRole::getId, excludeId));
        if (count != null && count > 0) {
            throw new BizException(400, "角色标识 " + roleKey + " 已存在");
        }
    }

    /**
     * 平铺菜单 → 树的逻辑已迁到 {@code MenuServiceImpl}：
     * 菜单树只有一棵，由菜单域自己负责组装，角色域只关心"授权了哪些 ID"。
     */

    private RoleVO toVO(SysRole r, Long userCount) {
        RoleVO vo = new RoleVO();
        vo.setId(r.getId());
        vo.setRoleName(r.getRoleName());
        vo.setRoleKey(r.getRoleKey());
        vo.setDataScope(r.getDataScope());
        vo.setSort(r.getSort());
        vo.setStatus(r.getStatus());
        vo.setRemark(r.getRemark());
        vo.setUserCount(userCount);
        vo.setCreateTime(r.getCreateTime());
        return vo;
    }
}
