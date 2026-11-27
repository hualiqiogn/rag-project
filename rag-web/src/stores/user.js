import { defineStore } from 'pinia'
import { getMe } from '../api/auth'

const TOKEN_KEY = 'rag_token'
const REFRESH_KEY = 'rag_refresh_token'
const PROFILE_KEY = 'rag_profile'

/**
 * 本次页面会话是否已经同步过用户信息。
 *
 * 放在模块作用域（而不是 state）是刻意的：
 * F5 刷新会重置整个 JS 运行时，它跟着归零 → 刷新后第一次路由跳转必然重新调 /auth/me；
 * 而单次会话内的后续路由跳转不再重复请求。
 *
 * 【为什么必须每次刷新都同步】侧边栏菜单和按钮权限来自登录时快照，
 * 管理员随时可能改授权。如果 profile 有缓存就永不更新，
 * 就会出现"管理员给角色分了新菜单，用户刷新一百次也看不到"——
 * 缓存的 convenience 与权限的实时性冲突时，权限数据永远选实时。
 */
let profileSynced = false

/**
 * 用户状态
 *
 * 存三样东西就够渲染整个后台：
 *   - token   ：请求凭证
 *   - roles   ：["ADMIN"]，决定是不是管理员
 *   - perms   ：["sys:user:list", ...]，决定哪颗按钮能点
 *   - menus   ：菜单树，决定侧边栏显示什么
 *
 * 【为什么要把菜单存在前端】
 * 侧边栏如果是写死的，那"给某个角色少授权一个菜单"就完全没效果——
 * 用户虽然进不去页面，但菜单还亮在那里，点了就是 403。
 * 菜单必须由后端按权限下发，前端只负责渲染。
 */
export const useUserStore = defineStore('user', {
  state: () => ({
    token: localStorage.getItem(TOKEN_KEY) || '',
    refreshToken: localStorage.getItem(REFRESH_KEY) || '',
    profile: JSON.parse(localStorage.getItem(PROFILE_KEY) || 'null')
  }),

  getters: {
    userInfo: (s) => s.profile,
    roles: (s) => s.profile?.roles || [],
    perms: (s) => s.profile?.perms || [],
    menus: (s) => s.profile?.menus || [],
    /**
     * 是否后台管理用户
     *
     * 优先看 userType（后端明确给出的类型），roles 兜底是为了兼容
     * 旧版本缓存里没有 userType 的 profile 对象。
     * 用"类型"而不是"角色名"判断，将来多一个后台角色也不会漏判。
     */
    isAdmin: (s) => s.profile?.userType === 1 || (s.profile?.roles || []).includes('ADMIN'),
    /** 是否前台注册用户（登录后只能进 AI 助手） */
    isFrontUser: (s) => s.profile?.userType === 2,
    displayName: (s) => s.profile?.nickname || s.profile?.username || '未登录'
  },

  actions: {
    /**
     * 确保用户信息可用：有 Token 时，每次页面加载（F5）强制从后端同步一次。
     *
     * <p>路由守卫每次导航都会调它；profileSynced 挡住了会话内的重复请求，
     * 所以成本是"每次刷新一个 /auth/me"，换来的效果是：
     * 管理员改完授权，用户刷新浏览器立刻生效，不用重新登录。
     *
     * <p>localStorage 里的 rag_profile 只做"刷新瞬间渲染兜底"——
     * 同步失败（Token 过期）时守卫会走登出，不会用旧数据继续骗人。
     */
    async ensureProfile() {
      if (!this.token) return null
      if (!profileSynced || !this.profile) {
        await this.loadProfile()
        profileSynced = true
      }
      return this.profile
    },

    /** 登录成功后写入访问令牌、刷新令牌与用户信息 */
    setLogin(loginVO) {
      this.applyTokens(loginVO)
      this.profile = loginVO
      profileSynced = true
      localStorage.setItem(PROFILE_KEY, JSON.stringify(loginVO))
    },

    /**
     * 应用一对新令牌（登录 / 静默刷新共用）
     *
     * <p>只改令牌字段、不覆盖 profile：/auth/refresh 返回的 VO 与登录 VO
     * 同结构，但刷新流程发生在任意业务请求中，贸然重建 profile 会丢掉
     * 当前页面正在用的菜单引用。
     *
     * @param {object} loginVO 含 token / refreshToken 的响应 data
     */
    applyTokens(loginVO) {
      this.token = loginVO.token || ''
      this.refreshToken = loginVO.refreshToken || ''
      localStorage.setItem(TOKEN_KEY, this.token)
      if (this.refreshToken) {
        localStorage.setItem(REFRESH_KEY, this.refreshToken)
      } else {
        // 老版本后端不返回 refreshToken，不要拿空串把存量令牌冲掉
        localStorage.removeItem(REFRESH_KEY)
      }
      this.profile = { ...(this.profile || {}), token: this.token, refreshToken: this.refreshToken }
      localStorage.setItem(PROFILE_KEY, JSON.stringify(this.profile))
    },

    /** 刷新页面后从后端重新拉一次（权限可能已被管理员改动） */
    async loadProfile() {
      if (!this.token) return null
      const res = await getMe()
      // /auth/me 不返回 token，合并时保住原有令牌
      this.profile = { ...res.data, token: this.token, refreshToken: this.refreshToken }
      localStorage.setItem(PROFILE_KEY, JSON.stringify(this.profile))
      return this.profile
    },

    /**
     * 按钮级权限判断
     *
     * ADMIN 直接放行：种子数据里 ADMIN 已被授予全部菜单，
     * 正常不需要这个后门；保留它是为了防止"新增菜单忘了授权"把管理员锁在门外。
     * 生产环境更严谨的做法是去掉后门，靠授权完整性保证。
     */
    hasPerm(code) {
      if (!code) return true
      return this.isAdmin || this.perms.includes(code)
    },

    logout() {
      this.token = ''
      this.refreshToken = ''
      this.profile = null
      profileSynced = false
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem(REFRESH_KEY)
      localStorage.removeItem(PROFILE_KEY)
    }
  }
})
