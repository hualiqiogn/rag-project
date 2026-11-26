import request from './request'

/**
 * 系统日志接口（只读）
 *
 * 日志表只增不改不删——审计数据一改就是改历史，所以这里没有任何写接口，
 * 页面上也只有筛选和翻页。
 */

// 登录日志分页：params = { pageNum, pageSize, username, status }
export function pageLoginLogs(params) {
  return request.get('/auth/logs/login', { params })
}

// 操作日志分页：params = { pageNum, pageSize, title, operName, status }
export function pageOperLogs(params) {
  return request.get('/auth/logs/oper', { params })
}
