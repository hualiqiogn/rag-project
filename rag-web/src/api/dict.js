import request from './request'

/**
 * 数据字典接口
 *
 * 两组接口对应两张表：
 *   /auth/dicts/types —— 字典类型（左侧列表）
 *   /auth/dicts/items —— 字典项（右侧表格）
 *
 * 最后一个 getDictItems 是给业务页面取下拉数据的，只返回启用项、不分页，
 * 和后台维护用的 getDictItemPage 不是一回事，别混用。
 */

// ---------- 字典类型 ----------
export function getDictTypePage(params) {
  return request.get('/auth/dicts/types', { params })
}

export function createDictType(data) {
  return request.post('/auth/dicts/types', data)
}

// dictType 字段后端会忽略，创建后不可修改
export function updateDictType(id, data) {
  return request.put(`/auth/dicts/types/${id}`, data)
}

// 有字典项时后端拒绝删除；内置字典（sys_ 开头）不允许删除
export function deleteDictType(id) {
  return request.delete(`/auth/dicts/types/${id}`)
}

// ---------- 字典项 ----------
export function getDictItemPage(params) {
  return request.get('/auth/dicts/items', { params })
}

export function createDictItem(data) {
  return request.post('/auth/dicts/items', data)
}

export function updateDictItem(id, data) {
  return request.put(`/auth/dicts/items/${id}`, data)
}

export function deleteDictItem(id) {
  return request.delete(`/auth/dicts/items/${id}`)
}

// ---------- 业务页面用 ----------
// 取某字典的可用项：[{ itemLabel, itemValue, tagType, isDefault }]
export function getDictItems(dictType) {
  return request.get(`/auth/dicts/items/${dictType}`)
}
