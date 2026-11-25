import request from './request'

/**
 * 角色管理相关接口
 *
 * 路径不带 /api 前缀（axios baseURL 已含），经 vite 代理 → 网关 /api/auth/** → rag-auth
 */

// 角色分页列表（带每个角色的用户数）
export function getRolePage(params) {
  return request.get('/auth/roles', { params })
}

// 启用中的角色列表（用户分配角色弹窗的下拉数据源）
export function getEnabledRoles() {
  return request.get('/auth/roles/enabled')
}

// 新增角色
export function createRole(data) {
  return request.post('/auth/roles', data)
}

// 修改角色（roleKey 后端会忽略，创建后不可改）
export function updateRole(id, data) {
  return request.put(`/auth/roles/${id}`, data)
}

// 删除角色（有用户挂着 / 超级管理员 会被后端拒绝）
export function deleteRole(id) {
  return request.delete(`/auth/roles/${id}`)
}

// 全量菜单树：已迁到 api/menu.js（菜单管理页与授权弹窗共用一份数据）
export { getMenuTree } from './menu'

// 角色已授权的菜单 ID（弹窗回显）
export function getRoleMenuIds(roleId) {
  return request.get(`/auth/roles/${roleId}/menus`)
}

// 保存角色授权（全量勾选结果，后端全删全插）
export function assignRoleMenus(roleId, menuIds) {
  return request.put(`/auth/roles/${roleId}/menus`, menuIds)
}

// 用户已分配的角色 ID（分配角色弹窗回显）
export function getUserRoles(userId) {
  return request.get(`/auth/users/${userId}/roles`)
}

// 给用户分配角色（全量角色 ID，后端全删全插）
export function assignUserRoles(userId, roleIds) {
  return request.put(`/auth/users/${userId}/roles`, roleIds)
}
