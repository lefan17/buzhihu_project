# syntax=docker/dockerfile:1
# ============================================================
# 不止乎 · 前端镜像（Vue 3 + Vite 构建 → Nginx 静态托管 + 后端 API 反代）
#
# 构建上下文必须是仓库根（不是 deploy/ 目录）：
#   docker build -f deploy/frontend.Dockerfile -t buzhihu-frontend:latest .
# 或在 deploy/ 目录下执行：
#   docker build -f frontend.Dockerfile -t buzhihu-frontend:latest ..
# docker compose 中已写好：context: ..  dockerfile: deploy/frontend.Dockerfile
# ============================================================

# ---------- 构建阶段：Node 20 + npm ci + npm run build ----------
FROM node:20-alpine AS build
WORKDIR /app

# 先拷依赖清单并安装（package-lock.json 必须与 package.json 同步，否则 npm ci 会报错）
COPY buzhihu_project/vue/package*.json ./
RUN npm ci --no-audit --no-fund

# 再拷前端源码（.dockerignore 已排除 node_modules / dist，不会覆盖上一步装好的依赖）
COPY buzhihu_project/vue/ ./
RUN npm run build \
 && test -f dist/index.html

# ---------- 运行阶段：Nginx 1.27（alpine） ----------
FROM nginx:1.27-alpine

# 站点配置：SPA history 路由 + 后端 API 分流反代 + 缓存 / gzip / 安全头，详见 deploy/nginx.conf 文件头
COPY deploy/nginx.conf /etc/nginx/conf.d/default.conf

# Vite 构建产物（buzhihu_project/vue/dist）拷入 Nginx 默认站点根目录
COPY --from=build /app/dist /usr/share/nginx/html

EXPOSE 80

# 沿用 nginx 基础镜像默认 ENTRYPOINT/CMD（nginx -g 'daemon off;'）
