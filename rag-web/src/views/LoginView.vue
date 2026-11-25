<template>
  <div class="login-page">
    <div class="brand">
      <div class="brand-logo">📚</div>
      <h1>RAG 智能知识库助手</h1>
      <p>Spring Boot 3.5 · Spring Cloud 2025 · Spring AI</p>
      <ul class="feature">
        <li>知识库检索增强问答，回答自带引用溯源</li>
        <li>大模型配置化管理，后台切换即刻生效</li>
        <li>Function Calling + MCP，工具调用与协议对接</li>
      </ul>
    </div>

    <el-card class="login-card" shadow="always">
      <h2 class="title">登录</h2>
      <p class="subtitle">后台管理员与前台用户共用同一个入口</p>

      <el-form ref="formRef" :model="form" :rules="rules" size="large" @keyup.enter="handleLogin">
        <el-form-item prop="username">
          <el-input v-model="form.username" placeholder="用户名" :prefix-icon="User" clearable />
        </el-form-item>
        <el-form-item prop="password">
          <el-input v-model="form.password" type="password" placeholder="密码"
                    :prefix-icon="Lock" show-password />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" class="login-btn" :loading="loading" @click="handleLogin">
            登 录
          </el-button>
        </el-form-item>
      </el-form>

      <div class="register-row">
        还没有账号？<el-link type="primary" :underline="false" @click="goRegister">立即注册</el-link>
      </div>

      <el-divider><span class="divider-text">演示账号（点击填充）</span></el-divider>
      <div class="accounts">
        <div class="account" @click="fill('naruto')">
          <el-tag type="danger" size="small">管理员</el-tag>
          <span>naruto / 123456</span>
        </div>
        <div class="account" @click="fill('sasuke')">
          <el-tag type="info" size="small">后台普通用户</el-tag>
          <span>sasuke / 123456</span>
        </div>
        <div class="account" @click="fill('hinata')">
          <el-tag type="success" size="small">前台注册用户</el-tag>
          <span>hinata / 123456</span>
        </div>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import { login } from '../api/auth'
import { useUserStore } from '../stores/user'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

const formRef = ref()
const loading = ref(false)
const form = reactive({ username: '', password: '' })
const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

// 从注册页跳过来时带着账号，直接预填，省得用户再敲一遍
if (route.query.username) {
  form.username = String(route.query.username)
}

function fill(username) {
  form.username = username
  form.password = '123456'
}

function goRegister() {
  router.push('/register')
}

async function handleLogin() {
  await formRef.value.validate()
  loading.value = true
  try {
    const res = await login(form)
    const vo = res.data
    // 后端一次性把 token / roles / perms / menus / userType 都返回，前端不用二次请求
    userStore.setLogin(vo)
    ElMessage.success(`欢迎回来，${vo.nickname || vo.username}`)

    // 有 redirect 就回原页面，否则按用户类型分流：
    //   1 后台管理用户 → 统计大屏
    //   2 前台注册用户 → AI 助手
    // 用 userType 而不是"角色里有没有 ADMIN"，因为类型是后端明确给出的，
    // 将来多一个后台角色（比如运营）也不会分流错。
    const target = route.query.redirect || (vo.userType === 1 ? '/admin/dashboard' : '/chat')
    router.push(target)
  } catch (e) {
    // 错误提示已由 axios 响应拦截器统一弹出（含"还可尝试 N 次"这类后端消息）
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 80px;
  padding: 0 40px;
  background: radial-gradient(circle at 20% 20%, #1e3a5f 0%, #0f172a 55%, #0b1120 100%);
}

.brand {
  color: #e2e8f0;
  max-width: 420px;
}

.brand-logo {
  font-size: 44px;
}

.brand h1 {
  margin: 12px 0 6px;
  font-size: 30px;
  letter-spacing: 1px;
}

.brand p {
  color: #7c8db5;
  font-size: 13px;
  margin: 0 0 24px;
}

.feature {
  list-style: none;
  padding: 0;
  margin: 0;
  color: #94a3b8;
  font-size: 14px;
  line-height: 2.2;
}

.feature li::before {
  content: '▸ ';
  color: #409eff;
}

.login-card {
  width: 380px;
  border-radius: 12px;
}

.title {
  text-align: center;
  margin: 4px 0;
  color: #1f2d3d;
}

.subtitle {
  text-align: center;
  color: #909399;
  font-size: 13px;
  margin: 0 0 22px;
}

.login-btn {
  width: 100%;
}

.register-row {
  text-align: center;
  font-size: 13px;
  color: #909399;
  margin-top: -6px;
}

.divider-text {
  color: #b7bec9;
  font-size: 12px;
}

.accounts {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.account {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 1px dashed #dcdfe6;
  border-radius: 6px;
  cursor: pointer;
  font-size: 13px;
  color: #606266;
  transition: all 0.2s;
}

.account:hover {
  border-color: #409eff;
  background: #ecf5ff;
}
</style>
