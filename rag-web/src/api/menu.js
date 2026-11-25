import request from './request'

/**
 * 菜单管理相关接口
 *
 * 路径不带 /api 前缀（axios baseURL 已含），经 vite 代理 → 网关 /api/auth/** → rag-auth
 */

/**
 * 全量菜单树（管理页表格 + 角色授权弹窗共用同一份数据）
 *
 * 返回字段比登录侧的菜单树全：menuName / perms / sort / visible / status / roleCount 都有。
 * 注意树节点的名称字段叫 menuName（不是 name），两侧 VO 是不同的模型。
 */
export function getMenuTree() {
  return request.get('/auth/menus')
}

// 新增菜单
export function createMenu(data) {
  return request.post('/auth/menus', data)
}

// 修改菜单（类型可从 M/C 改成 F，但要求该节点已无子节点）
export function updateMenu(id, data) {
  return request.put(`/auth/menus/${id}`, data)
}

// 删除菜单（有子节点 / 菜单管理自身 会被后端拒绝，并同步清理角色授权）
export function deleteMenu(id) {
  return request.delete(`/auth/menus/${id}`)
}
