import { defineConfig, mergeConfig } from 'vite'
import base from './vite.config'
// Isolated browser tests never proxy to the user's running application.
export default mergeConfig(
  base,
  defineConfig({
    server: {
      port: 5176,
      strictPort: true,
      proxy: { '/api': { target: 'http://127.0.0.1:18680', changeOrigin: false } },
    },
  }),
)
