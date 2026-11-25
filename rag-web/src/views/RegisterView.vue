<template>
  <div class="register-page">
    <div class="brand">
      <div class="brand-logo">📚</div>
      <h1>RAG 智能知识库助手</h1>
      <p>注册即可使用 AI 助手 · 无需管理员开通</p>
      <ul class="feature">
        <li>知识库检索增强问答，回答自带引用溯源</li>
        <li>多轮会话自动保存，随时回看历史提问</li>
        <li>工具广场：联网检索、计算、文档解析</li>
      </ul>
    </div>

    <el-card class="register-card" shadow="always">
      <h2 class="title">注册账号</h2>
      <p class="subtitle">注册的是「前台用户」，只能使用 AI 助手</p>

      <el-form ref="formRef" :model="form" :rules="rules" size="large" @keyup.enter="handleRegister">
        <el-form-item prop="username">
          <el-input v-model="form.username" placeholder="登录账号（字母开头，4~20 位）"
                    :prefix-icon="User" clearable />
        </el-form-item>
        <el-form-item prop="nickname">
          <el-input v-model="form.nickname" placeholder="昵称（不填则用账号名）"
                    :prefix-icon="Postcard" clearable />
        </el-form-item>
        <el-form-item prop="password">
          <el-input v-model="form.password" type="password" placeholder="密码（6~32 位）"
                    :prefix-icon="Lock" show-password />
        </el-form-item>
        <el-form-item prop="confirmPassword">
          <el-input v-model="form.confirmPassword" type="password" placeholder="确认密码"
                    :prefix-icon="Lock" show-password />
        </el-form-item>
        <el-form-item prop="email">
          <el-input v-model="form.email" placeholder="邮箱（选填，用于接收通知）"
                    :prefix-icon="Message" clearable />
        </el-form-item>

        <el-form-item>
          <el-button type="primary" class="submit-btn" :loading="loading" @click="handleRegister">
            注 册
          </el-button>
        </el-form-item>
      </el-form>

      <div class="footer">
        已有账号？<el-link type="primary" :underline="false" @click="goLogin">返回登录</el-link>
      </div>

      <!--
        这段提示是课上要讲的"安全设计"注脚：
        注册接口在全网可访问，所以类型和角色都不能由前端决定。
      -->
      <el-alert type="info" :closable="false" class="hint">
        注册账号的类型固定为「前台用户」，角色固定为「普通用户」，
        均由服务端写入，请求参数无法修改。
      </el-alert>
    </el-card>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Lock, Message, Postcard, User } from '@element-plus/icons-vue'
import { register } from '../api/auth'

const router = useRouter()

const formRef = ref()
const loading = ref(false)

const form = reactive({
  username: '',
  nickname: '',
  password: '',
  confirmPassword: '',
  email: ''
})

const validateConfirm = (rule, value, callback) => {
  if (!value) {
    callback(new Error('请再次输入密码'))
  } else if (value !== form.password) {
    callback(new Error('两次输入的密码不一致'))
  } else {
    callback()
  }
}

const rules = {
  username: [
    { required: true, message: '请输入登录账号', trigger: 'blur' },
    { pattern: /^[a-zA-Z][a-zA-Z0-9_]{3,19}$/, message: '字母开头，4~20 位字母/数字/下划线', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 32, message: '密码长度需在 6~32 位之间', trigger: 'blur' }
  ],
  confirmPassword: [{ validator: validateConfirm, trigger: 'blur' }],
  email: [{ type: 'email', message: '邮箱格式不正确', trigger: 'blur' }]
}

async function handleRegister() {
  await formRef.value.validate()
  loading.value = true
  try {
    // 注意：这里只提交白名单字段。类型和角色由服务端写死，
    // 前端多传 userType/roleIds 也会被后端丢弃（接口里根本没有这两个参数）
    await register({
      username: form.username,
      password: form.password,
      nickname: form.nickname || undefined,
      email: form.email || undefined
    })
    ElMessage.success('注册成功，请登录')
    // 带上账号去登录页，省得用户再敲一遍
    router.push({ path: '/login', query: { username: form.username } })
  } catch (e) {
    // 错误提示已由 axios 拦截器统一弹出（如"登录账号 xxx 已被占用"）
  } finally {
    loading.value = false
  }
}

function goLogin() {
  router.push('/login')
}
</script>

<style scoped>
.register-page {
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

.register-card {
  width: 400px;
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
  margin: 0 0 20px;
}

.submit-btn {
  width: 100%;
}

.footer {
  text-align: center;
  font-size: 13px;
  color: #909399;
  margin-bottom: 12px;
}

.hint {
  font-size: 12px;
}
</style>
