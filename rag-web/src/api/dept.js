import request from './request'

/**
 * 部门管理接口
 *
 * listEnabled（/auth/depts）与 tree（/auth/depts/tree）是同一张表的两个视图：
 * 下拉只给启用的，管理页要含停用的（否则停用的部门永远无法重新启用）。
 */

// 启用中的部门（用户管理弹窗下拉数据源，已有接口保持不动）
export function listEnabledDepts() {
  return request.get('/auth/depts')
}

// 部门树（管理页，含停用）
export function getDeptTree() {
  return request.get('/auth/depts/tree')
}

// 新增部门
export function createDept(data) {
  return request.post('/auth/depts', data)
}

// 修改部门（含移动，后端重算祖级路径）
export function updateDept(id, data) {
  return request.put(`/auth/depts/${id}`, data)
}

// 删除部门（有子部门或有在职用户时后端拒绝）
export function removeDept(id) {
  return request.delete(`/auth/depts/${id}`)
}
