import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '../router'

/**
 * 统一 axios 实例
 * - baseURL: /api，由 vite 代理转发到网关 8080
 * - 请求拦截：自动携带 Token
 * - 响应拦截：统一处理后端 R 结构（code=200 成功）
 */
const request = axios.create({
  baseURL: '/api',
  timeout: 30000
})

// 请求拦截器：带上 Token
request.interceptors.request.use((config) => {
  const token = localStorage.getItem('rag_token')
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
    // 注意字段名是 msg 不是 message：写错的话后端的业务提示（"角色标识已存在"、
    // "该菜单下还有 N 个子菜单"）永远弹不出来，前端只会显示兜底的"请求失败"
    if (res.code !== 200) {
      ElMessage.error(res.msg || '请求失败')
      // 401：Token 无效/过期，踢回登录页
      if (res.code === 401) {
        localStorage.removeItem('rag_token')
        router.push('/login')
      }
      return Promise.reject(new Error(res.msg || '请求失败'))
    }
    return res
  },
  (error) => {
    // HTTP 层错误（网关返回的 401 也可能在这里）
    if (error.response && error.response.status === 401) {
      localStorage.removeItem('rag_token')
      ElMessage.error('登录已过期，请重新登录')
      router.push('/login')
    } else {
      ElMessage.error(error.message || '网络异常')
    }
    return Promise.reject(error)
  }
)

export default request
