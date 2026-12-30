import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

// 后端 API 全部挂在根路径前缀下（Spring Boot 3.5 升级后路径不变）。
// 开发环境走 devServer 反向代理，前端代码与生产保持“同源相对路径”一致，
// 不依赖后端 CORS；生产构建由 nginx 反代这些前缀到后端。
const API_PREFIXES = [
  'blog', 'user', 'activity', 'activitySign', 'comment', 'report', 'category',
  'notice', 'admin', 'collect', 'likes', 'follow', 'files', 'dashboard',
  'notification', 'login', 'register', 'updatePassword'
]
const API_PROXY_RE = new RegExp(`^/(${API_PREFIXES.join('|')})(/|$)`)

export default defineConfig({
  plugins: [vue()],
  resolve: {
    // 原 Vue CLI 路由使用无扩展名导入（如 ../views/manager/403），Vite 默认不含 .vue，这里补上
    extensions: ['.mjs', '.js', '.ts', '.jsx', '.tsx', '.json', '.vue'],
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  server: {
    port: 8080,
    proxy: {
      // 正则代理：/login、/register、/updatePassword 等既是 POST API 又是前端 history 路由，
      // 浏览器 HTML 导航（Accept: text/html）时 bypass 返回 /index.html，交给 Vite 的 SPA 回退；
      // 其余 XHR/fetch/上传请求转发到后端 9091。
      [API_PROXY_RE.source]: {
        target: 'http://localhost:9091',
        changeOrigin: true,
        bypass(req) {
          const accept = req.headers && req.headers.accept
          if (accept && accept.includes('text/html')) {
            return '/index.html'
          }
        }
      }
    }
  },
  build: {
    // 目标定为 esnext，JS 压缩改用 terser：esbuild 的 JS 降级/压缩会在系统临时目录写临时文件，
    // 在受限环境/部分 Windows 沙箱下清理时报 Access is denied；terser 在主进程内完成，不受此限制
    target: 'esnext',
    minify: 'terser',
    chunkSizeWarningLimit: 2000
  }
})
