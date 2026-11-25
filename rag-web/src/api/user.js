import request from './request'

/**
 * 用户管理接口
 *
 * 后台管理用户（userType=1）与前台注册用户（userType=2）共用同一组接口，
 * 靠 userType 区分——后端会把这个值校验成 1 或 2 后写进 where 条件，
 * 前端换个参数也翻不到另一类用户。
 */

// 用户分页列表：params = { pageNum, pageSize, userType, keyword }
export function getUserPage(params) {
  return request.get('/auth/users', { params })
}

export function getUserDetail(id) {
  return request.get(`/auth/users/${id}`)
}

// 新增后台用户（类型由后端写死 1，请求体里没有 userType 字段）
export function createUser(data) {
  return request.post('/auth/users', data)
}

// 编辑用户资料（账号名、密码、类型都不在可改范围内）
export function updateUser(id, data) {
  return request.put(`/auth/users/${id}`, data)
}

// 管理员重置密码（不需要旧密码）
export function resetUserPassword(id, newPassword) {
  return request.put(`/auth/users/${id}/password`, { newPassword })
}

// 启用 / 禁用：status 0 正常 1 禁用
export function changeUserStatus(id, status) {
  return request.put(`/auth/users/${id}/status`, null, { params: { status } })
}

// 删除用户（逻辑删除；不能删自己、不能删超级管理员）
export function deleteUser(id) {
  return request.delete(`/auth/users/${id}`)
}

// 修改本人资料
export function updateMyProfile(data) {
  return request.put('/auth/me/profile', data)
}

// 修改本人密码：需要旧密码
export function changeMyPassword(data) {
  return request.put('/auth/me/password', data)
}

// 启用中的部门列表（新增/编辑用户弹窗的部门下拉）
export function getDepts() {
  return request.get('/auth/depts')
}
