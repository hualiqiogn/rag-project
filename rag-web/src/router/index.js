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
      {
        path: 'admin/dashboard',
        name: 'Dashboard',
        component: () => import('../views/admin/DashboardView.vue'),
        meta: { title: '统计大屏', perm: 'sys:dashboard', admin: true }
      },
      {
        // 大模型管理：tab 内切换「大模型管理 / 场景配置」。
        // 场景配置没有单独的路由与菜单：它是模型管理的第二个视角，
        // 分两个菜单只会让用户在两页之间来回跳。
        path: 'admin/model',
        name: 'ModelManage',
        component: () => import('../views/admin/ModelManageView.vue'),
        meta: { title: '大模型管理', perm: 'ai:model:list', admin: true }
      },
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
        // 采集管理：任务配置 + 立即执行 + 执行日志，服务是 rag-ingest(8084)
        path: 'admin/crawl',
        name: 'CrawlManage',
        component: () => import('../views/admin/CrawlManageView.vue'),
        meta: { title: '采集管理', perm: 'crawl:task:list', admin: true }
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
        path: 'admin/notice',
        name: 'NoticeManage',
        component: () => import('../views/admin/NoticeManageView.vue'),
        meta: { title: '公告管理', perm: 'sys:notice:list', admin: true }
      },
      {
        // 数据字典：左侧字典类型 + 右侧字典项，一个页面管两张表
        path: 'admin/dict',
        name: 'DictManage',
        component: () => import('../views/admin/DictManageView.vue'),
        meta: { title: '数据字典', perm: 'sys:dict:list', admin: true }
      },
      {
        path: 'admin/system',
        name: 'SystemManage',
        component: () => import('../views/admin/PlaceholderView.vue'),
        meta: { title: '系统管理', perm: 'sys:manage', admin: true }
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
