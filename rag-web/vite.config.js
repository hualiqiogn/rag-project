import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 开发服务器端口 5173，所有 /api 请求代理到后端网关 8080
// 学生不需要关心跨域：浏览器只跟 5173 说话，代理是 vite 服务端转发的
export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
        // 注意：不要写 rewrite！网关路由规则就是按 /api/** 匹配的
      }
    }
  }
})
