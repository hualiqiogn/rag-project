<template>
  <el-container class="layout">
    <!-- ============ 侧边栏：完全由后端下发的菜单树渲染 ============ -->
    <el-aside :width="isCollapse ? '64px' : '220px'" class="aside">
      <div class="logo">
        <span class="logo-icon">📚</span>
        <span v-show="!isCollapse" class="logo-text">RAG 知识库</span>
      </div>

      <el-menu :default-active="activeMenu" :collapse="isCollapse" :collapse-transition="false"
               router background-color="#0f172a" text-color="#94a3b8" active-text-color="#ffffff">
        <template v-for="menu in userStore.menus" :key="menu.id">
          <!-- 目录（有子菜单） -->
          <el-sub-menu v-if="menu.children && menu.children.length" :index="menu.path || String(menu.id)">
            <template #title>
              <el-icon><component :is="menu.icon || 'Folder'" /></el-icon>
              <span>{{ menu.name }}</span>
            </template>
            <el-menu-item v-for="child in menu.children" :key="child.id" :index="child.path">
              <el-icon><component :is="child.icon || 'Document'" /></el-icon>
              <template #title>{{ child.name }}</template>
            </el-menu-item>
          </el-sub-menu>

          <!-- 单个菜单（无子项） -->
          <el-menu-item v-else :index="menu.path">
            <el-icon><component :is="menu.icon || 'Menu'" /></el-icon>
            <template #title>{{ menu.name }}</template>
          </el-menu-item>
        </template>
      </el-menu>

      <div v-show="!isCollapse" class="aside-footer">
        当前角色
        <el-tag :type="userStore.isAdmin ? 'danger' : 'info'" size="small" effect="dark">
          {{ userStore.isAdmin ? '超级管理员' : '普通用户' }}
        </el-tag>
      </div>
    </el-aside>

    <el-container>
      <!-- ============ 顶栏 ============ -->
      <el-header class="header">
        <div class="header-left">
          <el-icon class="collapse-btn" @click="isCollapse = !isCollapse">
            <component :is="isCollapse ? 'Expand' : 'Fold'" />
          </el-icon>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item :to="{ path: '/' }">首页</el-breadcrumb-item>
            <el-breadcrumb-item v-if="parentMenuName">{{ parentMenuName }}</el-breadcrumb-item>
            <el-breadcrumb-item>{{ $route.meta.title }}</el-breadcrumb-item>
          </el-breadcrumb>
        </div>

        <div class="header-right">
          <el-tooltip content="权限点数量：决定你能看到哪些按钮" placement="bottom">
            <el-tag size="small" type="info" effect="plain">权限 {{ userStore.perms.length }} 项</el-tag>
          </el-tooltip>

          <el-dropdown @command="handleCommand">
            <span class="user-info">
              <el-avatar :size="30" class="avatar">{{ avatarText }}</el-avatar>
              <span class="name">{{ userStore.displayName }}</span>
              <el-icon><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>
                  {{ userStore.userInfo?.username }} · {{ userStore.roles.join(',') }}
                </el-dropdown-item>
                <el-dropdown-item divided command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <!-- ============ 内容区 ============ -->
      <el-main class="main">
        <router-view v-slot="{ Component }">
          <transition name="fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '../../stores/user'
import { logout as logoutApi } from '../../api/auth'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const isCollapse = ref(false)

// 菜单叶子路径合集：既用于高亮，也用于面包屑反查父目录
const leafPaths = computed(() => {
  const list = []
  for (const m of userStore.menus) {
    if (m.children?.length) {
      m.children.forEach((c) => c.path && list.push(c.path))
    } else if (m.path) {
      list.push(m.path)
    }
  }
  return list
})

/**
 * 侧边栏高亮项
 *
 * 不能直接用 $route.path：菜单项 index 是固定路径（/admin/kb），
 * 而子页面是 /admin/kb/doc。精确匹配会让进入子页面后整条菜单失去高亮，
 * 用户会以为自己"跳出了当前模块"。
 * 这里按前缀匹配并取最长的那个，父子路径都能正确归位。
 */
const activeMenu = computed(() => {
  const path = route.path
  const hit = leafPaths.value
    .filter((p) => path === p || path.startsWith(p + '/'))
    .sort((a, b) => b.length - a.length)[0]
  return hit || path
})

// 面包屑的中间层：从菜单树里反查当前路由属于哪个目录（同样按前缀匹配）
const parentMenuName = computed(() => {
  const path = route.path
  for (const m of userStore.menus) {
    const matched = m.children?.some(
      (c) => c.path && (path === c.path || path.startsWith(c.path + '/'))
    )
    if (matched) return m.name
  }
  return ''
})

const avatarText = computed(() => (userStore.displayName || '?').slice(0, 1))

async function handleCommand(cmd) {
  if (cmd !== 'logout') return
  try {
    await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
  } catch {
    return
  }
  try {
    await logoutApi()
  } catch {
    // 登出接口失败不影响前端清状态
  }
  userStore.logout()
  ElMessage.success('已退出登录')
  router.push('/login')
}
</script>

<style scoped>
.layout {
  height: 100%;
}

.aside {
  background-color: #0f172a;
  transition: width 0.2s;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.logo {
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: #fff;
  font-weight: 600;
  font-size: 16px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  white-space: nowrap;
}

.logo-icon {
  font-size: 20px;
}

.aside-footer {
  margin-top: auto;
  padding: 14px 18px;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
  color: #64748b;
  font-size: 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.aside :deep(.el-menu) {
  border-right: none;
}

.header {
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: #fff;
  border-bottom: 1px solid #e6e8eb;
  padding: 0 20px;
}

.header-left {
  display: flex;
  align-items: center;
  gap: 16px;
}

.collapse-btn {
  font-size: 18px;
  cursor: pointer;
  color: #606266;
}

.header-left :deep(.el-breadcrumb) {
  font-size: 14px;
}

.header-right {
  display: flex;
  align-items: center;
  gap: 16px;
}

.user-info {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  color: #303133;
  outline: none;
}

.avatar {
  background: #409eff;
  color: #fff;
  font-size: 13px;
}

.name {
  font-size: 14px;
}

.main {
  background-color: #f5f7fa;
  padding: 16px;
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.15s;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}
</style>
