import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '../router'
import { refreshAccessToken } from './auth'
import { useUserStore } from '../stores/user'

/**
 * 统一 axios 实例
 * - baseURL: /api，由 vite 代理转发到网关 8080
 * - 请求拦截：自动携带 access token
 * - 响应拦截：统一处理后端 R 结构（code=200 成功），401 先尝试静默续期
 *
 * 【为什么要静默续期】access token 有效期短（安全），但用户正在填表单时
 * 突然被踢回登录页体验很差。登录时额外拿一个长有效期的 refresh token，
 * 401 时用它换一对新令牌，请求原样重放一次，用户无感知。
 * refresh token 只能打 /auth/refresh（网关白名单），不能访问业务接口。
 */

const TOKEN_KEY = 'rag_token'
const REFRESH_KEY = 'rag_refresh_token'

/**
 * 并发去重：一屏同时发 5 个请求，5 个都 401 时只换一次令牌。
 * 模块级变量在页面刷新时归零，不跨会话留存。
 */
let refreshing = null

/**
 * 清空本地登录态并踢回登录页
 *
 * @param {string} message 提示文案，空串表示不弹（避免重复提示）
 */
function expireSession(message) {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(REFRESH_KEY)
  try {
    useUserStore().logout()
  } catch {
    // 应用尚未挂载时 Pinia 未激活，localStorage 已清，路由守卫会兜底
  }
  if (message) {
    ElMessage.error(message)
  }
  router.push('/login')
}

/**
 * 发起一次令牌刷新（并发调用共享同一个 Promise）
 *
 * @returns {Promise<string>} 新的 access token
 */
function doRefresh() {
  if (!refreshing) {
    refreshing = refreshAccessToken(localStorage.getItem(REFRESH_KEY) || '')
      .then((res) => {
        if (res.code !== 200 || !res.data || !res.data.token) {
          throw new Error(res.msg || '刷新令牌无效')
        }
        const vo = res.data
        localStorage.setItem(TOKEN_KEY, vo.token)
        localStorage.setItem(REFRESH_KEY, vo.refreshToken || '')
        try {
          useUserStore().applyTokens(vo)
        } catch {
          // 同上：Pinia 未激活时只落 localStorage，下次路由守卫会读到新值
        }
        return vo.token
      })
      .finally(() => {
        refreshing = null
      })
  }
  return refreshing
}

/**
 * 401 统一处理：有 refresh token 就续期并重放一次，否则登出
 *
 * @param {object} config 触发 401 的请求配置
 * @param {string} message 后端提示
 * @returns {Promise} 重放结果或 rejected Promise
 */
async function handleUnauthorized(config, message) {
  const canRetry = !config._skipAuthRefresh && !config._retried && localStorage.getItem(REFRESH_KEY)
  if (!canRetry) {
    expireSession(message || '登录已过期，请重新登录')
    return Promise.reject(new Error(message || '登录已过期'))
  }
  config._retried = true
  try {
    const token = await doRefresh()
    config.headers = config.headers || {}
    config.headers.Authorization = `Bearer ${token}`
    return await request(config)
  } catch (e) {
    expireSession('登录已过期，请重新登录')
    return Promise.reject(e)
  }
}

const request = axios.create({
  baseURL: '/api',
  timeout: 30000
})

// 请求拦截器：带上 Token
request.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

// 响应拦截器：统一处理业务码
request.interceptors.response.use(
  (response) => {
    const res = response.data
    // 后端统一返回 R{code, msg, data}
    // 注意字段名是 msg 不是 message：写错的话后端的业务提示永远弹不出来
    if (res.code !== 200) {
      if (res.code === 401 && !response.config._skipAuthRefresh) {
        return handleUnauthorized(response.config, res.msg)
      }
      ElMessage.error(res.msg || '请求失败')
      return Promise.reject(new Error(res.msg || '请求失败'))
    }
    return res
  },
  (error) => {
    // HTTP 层错误（网关返回的 401 也可能在这里）
    if (error.response && error.response.status === 401) {
      return handleUnauthorized(error.config || {}, '登录已过期，请重新登录')
    }
    ElMessage.error(error.message || '网络异常')
    return Promise.reject(error)
  }
)

/**
 * 供流式请求（fetch，不走 axios）复用的刷新入口
 *
 * @returns {Promise<string>} 新的 access token
 */
export function refreshAccessTokenForStream() {
  return doRefresh()
}

export default request
