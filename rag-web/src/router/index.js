import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../stores/user'

/**
 * 路由表
 *
 * meta.perm 是该路由要求的权限点（对应 sys_menu.perms），
 * 守卫里统一校验——**权限判断只写一处**，不要散落在每个页面里。
 *
 * 后台页面全部走懒加载：不进后台的用户根本不会下载这些 chunk。
 */
const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('../views/LoginView.vue'),
    // guest: 未登录可访问；已登录访问会直接跳回首页
    meta: { title: '登录', guest: true }
  },
  {
    path: '/register',
    name: 'Register',
    component: () => import('../views/RegisterView.vue'),
    meta: { title: '注册', guest: true }
  },
  {
    path: '/',
    component: () => import('../views/layout/AdminLayout.vue'),
    children: [
      // 访问根路径时按角色分流：管理员进大屏，普通用户进 AI 助手
      {
        path: '',
        redirect: () => (useUserStore().isAdmin ? '/admin/dashboard' : '/chat')
      },
      // ===== 前台（用户端）=====
      {
        path: 'chat',
        name: 'Chat',
        component: () => import('../views/ChatView.vue'),
        meta: { title: 'AI 助手', perm: 'ai:chat' }
      },
      // ===== 后台（管理端）=====
      //
      // 【路由与菜单的关系】侧边栏由后端 sys_menu 下发（rag_auth），
      // 这里只是"菜单能点开的地址都在哪"的登记处。两者必须同名同路径——
      // 菜单有、路由没有 = 点了 404；路由有、菜单没有 = 页面进不去（只能手输地址）。
      //
      // 【顺序与分组】下面的分组顺序 = sql/81_reorg_menu.sql 里的 sort，
      // 一眼能对上：系统管理 → 模型管理 → 知识库 → 会话管理 → 数据采集 → 统计分析。

      // ---- 系统管理 ----
      {
        // 部门管理：树形表格 + 增删改（后端 /auth/depts 全套接口）
        path: 'admin/dept',
        name: 'DeptManage',
        component: () => import('../views/admin/DeptManageView.vue'),
        meta: { title: '部门管理', perm: 'sys:dept:list', admin: true }
      },
      {
        path: 'admin/user',
        name: 'UserManage',
        component: () => import('../views/admin/UserManageView.vue'),
        meta: { title: '用户管理', perm: 'sys:user:list', admin: true }
      },
      {
        path: 'admin/role',
        name: 'RoleManage',
        component: () => import('../views/admin/RoleManageView.vue'),
        meta: { title: '角色管理', perm: 'sys:role:list', admin: true }
      },
      {
        path: 'admin/menu',
        name: 'MenuManage',
        component: () => import('../views/admin/MenuManageView.vue'),
        meta: { title: '菜单管理', perm: 'sys:menu:list', admin: true }
      },
      {
        // 数据字典：左侧字典类型 + 右侧字典项，一个页面管两张表
        path: 'admin/dict',
        name: 'DictManage',
        component: () => import('../views/admin/DictManageView.vue'),
        meta: { title: '数据字典', perm: 'sys:dict:list', admin: true }
      },
      {
        path: 'admin/notice',
        name: 'NoticeManage',
        component: () => import('../views/admin/NoticeManageView.vue'),
        meta: { title: '公告管理', perm: 'sys:notice:list', admin: true }
      },
      {
        // 日志管理：登录日志 + 操作日志双 tab（后端 /auth/logs/*）
        path: 'admin/log',
        name: 'LogManage',
        component: () => import('../views/admin/LogManageView.vue'),
        meta: { title: '日志管理', perm: 'sys:log:list', admin: true }
      },

      // ---- 模型管理 ----
      {
        // 大模型管理：tab 内切换「大模型管理 / 场景配置」。
        // 场景配置同时有独立菜单入口（/admin/model/scene），两边不冲突：
        // 这里能直接改，那边是给"以后拆成独立页面"留的位置。
        path: 'admin/model',
        name: 'ModelManage',
        component: () => import('../views/admin/ModelManageView.vue'),
        meta: { title: '大模型管理', perm: 'ai:model:list', admin: true }
      },
      {
        // 场景管理：场景-模型绑定与降级顺序（/ai/scenes）
        path: 'admin/model/scene',
        name: 'SceneManage',
        component: () => import('../views/admin/SceneManageView.vue'),
        meta: { title: '场景管理', perm: 'ai:scene:edit', admin: true }
      },
      {
        // MCP 工具管理：工具清单 + 外部 Agent 调用日志（/ai/mcp/**）
        path: 'admin/mcp',
        name: 'McpManage',
        component: () => import('../views/admin/McpManageView.vue'),
        meta: { title: 'MCP 工具', perm: 'mcp:tool:list', admin: true }
      },

      // ---- 知识库 ----
      {
        // 知识库管理：知识库 CRUD（文档、分块在后续阶段接入）
        path: 'admin/kb',
        name: 'KbManage',
        component: () => import('../views/admin/KbManageView.vue'),
        meta: { title: '知识库管理', perm: 'kb:doc:list', admin: true }
      },
      {
        // 文档管理：某个知识库下的文档只读列表。
        // 库标识走 query（?kbId=1）而不是 path 动态段：动态段会让菜单高亮和
        // 面包屑失效（它们按 route.path 精确匹配），而 query 变化不影响 path。
        path: 'admin/kb/doc',
        name: 'KbDocManage',
        component: () => import('../views/admin/DocManageView.vue'),
        meta: { title: '文档管理', perm: 'kb:doc:list', admin: true }
      },
      {
        // 分块管理：入库管线产物 kb_chunk 按文档浏览 + 元数据预览
        path: 'admin/kb/chunk',
        name: 'KbChunkManage',
        component: () => import('../views/admin/KbChunkManageView.vue'),
        meta: { title: '分块管理', perm: 'kb:chunk:list', admin: true }
      },

      // ---- 会话管理 ----
      {
        // 会话管理：chat_session 跨用户列表（AdminChatController /ai/admin/chat/sessions）
        path: 'admin/session',
        name: 'SessionManage',
        component: () => import('../views/admin/SessionManageView.vue'),
        meta: { title: '会话管理', perm: 'chat:session:list', admin: true }
      },
      {
        // 消息管理：chat_message 明细（意图/改写句/token/审核状态/反馈聚合）
        path: 'admin/session/message',
        name: 'MessageManage',
        component: () => import('../views/admin/MessageManageView.vue'),
        meta: { title: '消息管理', perm: 'chat:message:list', admin: true }
      },

      // ---- 数据采集 ----
      {
        // 数据抓取：抓取结果的落地视图（日志 + 任务维度）
        path: 'admin/crawl/fetch',
        name: 'CrawlFetch',
        component: () => import('../views/admin/CrawlFetchView.vue'),
        meta: { title: '数据抓取', perm: 'crawl:fetch:list', admin: true }
      },
      {
        // 任务管理：任务配置 + 立即执行 + 执行日志（原菜单名「采集管理」）
        path: 'admin/crawl',
        name: 'CrawlManage',
        component: () => import('../views/admin/CrawlManageView.vue'),
        meta: { title: '任务管理', perm: 'crawl:task:list', admin: true }
      },

      // ---- 统计分析 ----
      {
        path: 'admin/dashboard',
        name: 'Dashboard',
        component: () => import('../views/admin/DashboardView.vue'),
        meta: { title: '统计大屏', perm: 'sys:dashboard', admin: true }
      },
      {
        // 模型统计：按模型维度的调用量/耗时/token/失败率
        path: 'admin/stats/model',
        name: 'ModelStats',
        component: () => import('../views/admin/ModelStatsView.vue'),
        meta: { title: '模型统计', perm: 'stats:model:list', admin: true }
      },
      {
        // 会话统计：近 30 天新建/活跃会话与消息量
        path: 'admin/stats/session',
        name: 'SessionStats',
        component: () => import('../views/admin/SessionStatsView.vue'),
        meta: { title: '会话统计', perm: 'stats:session:list', admin: true }
      },
      {
        // 场景统计：按场景 × 模型的 token 消耗与调用量
        path: 'admin/stats/scene',
        name: 'SceneStats',
        component: () => import('../views/admin/SceneStatsView.vue'),
        meta: { title: '场景统计', perm: 'stats:scene:list', admin: true }
      }
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/'
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

/**
 * 全局前置守卫：三道关
 *
 * ① 没 Token → 踢回登录页（带 redirect，登录后回原页面）
 * ② 有 Token 但没用户信息（刷新页面）→ 调 /auth/me 恢复；失败说明 Token 失效 → 清空重登
 * ③ 有 Token 但缺权限 → 提示并送回首页
 */
router.beforeEach(async (to) => {
  const userStore = useUserStore()

  // 访客页（登录、注册）：已登录就不再让进来，直接回首页
  if (to.meta?.guest) {
    return userStore.token ? '/' : true
  }

  // 每次页面加载（F5）强制同步一次用户信息：菜单/权限可能已被管理员改动
  // ensureProfile 内部用 profileSynced 标记挡住会话内的重复请求
  if (!userStore.token) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }

  try {
    await userStore.ensureProfile()
  } catch (e) {
    userStore.logout()
    return { path: '/login', query: { redirect: to.fullPath } }
  }

  if (to.meta?.perm && !userStore.hasPerm(to.meta.perm)) {
    ElMessage.warning('没有访问该页面的权限')
    return '/chat'
  }
})

// 动态标题：浏览器标签页显示"页面名 - RAG 知识库"
router.afterEach((to) => {
  const base = 'RAG 智能知识库'
  document.title = to.meta?.title ? `${to.meta.title} - ${base}` : base
})

export default router
