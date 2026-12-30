import { defineConfig, mergeConfig } from 'vite'
import base from './vite.config.ts'

// 测试不能复用开发服务器，也不能把写请求转发给默认的 8080 应用。
export default mergeConfig(
  base,
  defineConfig({
    server: {
      proxy: { '/api': { target: 'http://127.0.0.1:18080', changeOrigin: false } },
    },
  }),
)
