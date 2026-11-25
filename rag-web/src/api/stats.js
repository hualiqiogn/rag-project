import request from './request'

/**
 * 统计大屏接口（只读聚合，数据源 ai_call_log + chat_message）
 *
 * 响应拦截器 return 的是整个 R{code,msg,data}，页面必须 res.data 取数。
 * 错误提示拦截器已统一弹 ElMessage，页面不要重复弹。
 */

/**
 * 总览：今日/累计提问、token、调用、失败率(0~1)、命中率(0~1)、TOP 模型
 */
export function getOverview() {
  return request.get('/ai/stats/overview')
}

/**
 * 近 N 天趋势（缺失日期后端已补零，按返回顺序画）
 *
 * @param {number} days 天数，7 / 14 / 30
 */
export function getTrend(days) {
  return request.get('/ai/stats/trend', { params: { days } })
}

/**
 * 场景调用占比（percent 0~1，sceneName 已映射好）
 */
export function getSceneShare() {
  return request.get('/ai/stats/scene-share')
}
