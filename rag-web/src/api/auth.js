import request from './request'

/**
 * 认证相关接口
 *
 * 路径都不带 /api 前缀——axios 实例的 baseURL 已经是 /api，
 * vite 代理会把 /api 原样转给网关（注意：不 rewrite，网关路由按 /api/** 匹配）
 */

// 登录（网关白名单放行，不需要 Token）
export function login(data) {
  return request.post('/auth/login', data)
}

// 当前用户信息（刷新页面后用它恢复角色/权限/菜单）
export function getMe() {
  return request.get('/auth/me')
}

/**
 * 刷新令牌换新的 access/refresh 令牌
 *
 * 网关白名单放行，不需要 Authorization。调用方在 api/request.js 里，
 * 这里只做接口定义，避免每个业务页面各写一套续期逻辑。
 */
export function refreshAccessToken(refreshToken) {
  // _skipAuthRefresh：响应拦截器据此不再尝试二次刷新，避免 refresh 失败时自己递归自己
  return request.post('/auth/refresh', { refreshToken }, { _skipAuthRefresh: true })
}

/**
 * 前台自助注册
 *
 * 请求体只有账号、密码、昵称、邮箱、手机号——类型和角色由服务端决定，
 * 前端就算多传 userType/roleIds 也会被后端丢弃。
 */
export function register(data) {
  return request.post('/auth/register', data)
}

// 用户管理的增删改查已迁到 api/user.js（用户域和认证域分开，别越放越乱）

// 登出（JWT 无状态，服务端只是返回成功）
export function logout() {
  return request.post('/auth/logout')
}
