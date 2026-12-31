# 不止乎 · 部署与运维手册（DEPLOY）

> 适用版本：后端 Spring Boot 3.5.16 / Java 17，前端 Vue 3 + Vite，数据库 MySQL 8.4 (LTS)。
> 本文档所有命令均在**仓库根目录**（`buzhihu_project`，即 Git 根 / 含 `deploy/` 与 `manager.sql` 的那一层）执行。
> 文中的部署物均经过 `docker compose config` 与 YAML / Nginx 配置静态核对；**三容器（mysql 8.4 / backend / frontend）已在本机 Docker Desktop（Linux 容器）用 `docker compose -f deploy/docker-compose.yml up -d --build` 实际构建并启动**，首次启动后经 Nginx 入口完成登录、看板、静态资源与 API 反代冒烟（证据见 `docs/UPGRADE_REPORT.md` 第 4 节与 `_audit/docker_compose_up3.log`（成功构建启动，exit=0）、`_audit/docker_verify.log`（手写冒烟留痕）；第 1/2 次失败构建记录为 `_audit/docker_compose_up.log`、`_audit/docker_compose_up2.log`）。

## 1. 部署架构

```text
浏览器
  │  HTTP :${PUBLIC_PORT:-8080}（生产建议前置 SLB / 宿主 Nginx 终止 TLS，对外 443）
  ▼
frontend 容器（nginx:1.27-alpine）
  ├─ /、/login、/register、/front/**、/home、/admin … → index.html（Vue Router history 路由）
  └─ /blog/、/user/、/activity/ … 等后端 API 前缀 → proxy_pass → backend:9091
                                                     │
backend 容器（eclipse-temurin:17-jre，非 root 用户 appuser）  ◄─ depends_on: mysql healthy
  ├─ Spring Boot 3.5.16，SPRING_PROFILES_ACTIVE=prod，端口 9091（不发布到宿主机）
  ├─ 启动时 Flyway 自动迁移；上传文件写入 /app/files（命名卷 buzhihu_uploads）
  └─ 健康检查 GET http://127.0.0.1:9091/actuator/health
                                                     │
mysql 容器（mysql:8.4）  ◄─ 数据卷 buzhihu_mysql_data；首次初始化导入 manager.sql
```

| 文件 | 作用 |
|---|---|
| `deploy/backend.Dockerfile` | 多阶段：`maven:3.9-eclipse-temurin-17` 构建 fat jar → `eclipse-temurin:17-jre` 运行；构建阶段 `COPY deploy/maven-settings.xml` 并 `mvn -B -s maven-settings.xml -DskipTests package`，`RUN --mount=type=cache,target=/root/.m2/repository` 复用依赖缓存（构建机需 BuildKit，Docker Desktop/23+ 默认开启）；非 root；`JAVA_OPTS` 可注入；`UPLOAD_DIR=/app/files`；运行阶段不调用 `apt-get`（无 curl 安装），健康检查用基础镜像自带 `bash` 的 `/dev/tcp` 内建探测；把 `buzhihu_project/files/` 的 2 张种子演示图 COPY 进 `/app/files`（空命名卷首次创建时由 Docker 复制进卷） |
| `deploy/maven-settings.xml` | 构建期 Maven 设置：只把 `central` 镜像到 `https://maven.aliyun.com/repository/public`（本机实测直连 Maven Central 下载 `logback-classic:1.5.34` 曾握手失败）。不使用阿里云的机器：删除本文件，并去掉 `backend.Dockerfile` 中的 `-s maven-settings.xml`（或改为自建 mirror/代理） |
| `deploy/frontend.Dockerfile` | 多阶段：`node:20-alpine` 执行 `npm ci` + `npm run build` → `nginx:1.27-alpine` 托管 `dist/` 与反代配置 |
| `deploy/nginx.conf` | SPA history 路由、API 前缀分流、`/login`/`/register` 按方法分流、缓存、gzip、安全头 |
| `deploy/docker-compose.yml` | `mysql` + `backend` + `frontend` 三服务编排（Compose v2，无 `version` 字段） |
| `deploy/.env.example` | 环境变量模板（占位值，不含真实密钥） |
| `.dockerignore` | 构建上下文排除 `node_modules`、`dist`、`target`、本地上传的 `files`、`_audit`、`_m2repo`、`.git` 等，仅放行 `buzhihu_project/files/` 下的 2 张种子演示图（`1697438073596-avatar.png`、`1744708788527-bingyin.jpg`） |
| `.github/workflows/ci.yml` | GitHub Actions：后端 `mvn package` + 前端 `npm ci && npm run build` |

**构建上下文约定**：两个 Dockerfile 都假设构建上下文是**仓库根**（`COPY buzhihu_project/...` 与 `COPY deploy/nginx.conf`）。在 `deploy/` 目录下手工构建时用 `-f backend.Dockerfile ... ..`。Compose 中已写 `context: ..`。

## 2. 环境变量

| 变量 | 使用方 | 说明 | 缺省 |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | backend | `dev` / `prod`；Compose 固定为 `prod` | `dev` |
| `DB_URL` | backend | JDBC URL；Compose 指向 `mysql:3306/xm-blog` | dev 本地 `localhost:3306/xm-blog` |
| `DB_USERNAME` | backend | 数据库账号 | `root`（Compose 可用 `DB_USERNAME` 覆盖） |
| `DB_PASSWORD` | backend / mysql | Compose 中两端都取 `MYSQL_ROOT_PASSWORD` | dev `123456`；**prod 必填** |
| `JWT_SECRET` | backend | 至少 32 字节随机串；`openssl rand -base64 48` 生成 | dev 有开发默认串；**prod 必填，过短拒绝启动** |
| `CORS_ALLOWED_ORIGINS` | backend | 允许跨域的前端来源（逗号分隔，支持通配模式） | dev `*`；Compose 未设置时回退 `http://localhost:${PUBLIC_PORT:-8080}`；**prod 请设为实际对外地址** |
| `PUBLIC_BASE_URL` | backend | 文件/资源对外访问基址；留空返回相对路径 `/files/xxx` | 空 |
| `UPLOAD_DIR` | backend | 上传/读取目录（`app.upload-dir`）；镜像内为 `/app/files`，compose 挂 `uploads` 卷 | 本地默认 工作目录/files（`mvn spring-boot:run` 固定在工程根运行）；镜像 `/app/files` |
| `PUBLIC_PORT` | Compose | 宿主机发布端口 → frontend:80 | `8080` |
| `JAVA_OPTS` | Compose / backend 镜像 | JVM 参数 | `-Xms256m -Xmx512m` |

说明：

- `application.yml` 的占位写法：`${DB_URL:...}`、`${DB_USERNAME:root}`、`${DB_PASSWORD:123456}`、`${SPRING_PROFILES_ACTIVE:dev}`、`${JWT_SECRET:dev-only-change-me-please-32bytes-min}`、`${CORS_ALLOWED_ORIGINS:*}`。这些默认值只在 dev 生效。
- `application-prod.yml` 中 `spring.datasource.username: ${DB_USERNAME}`、`spring.datasource.password: ${DB_PASSWORD}`、`jwt.secret: ${JWT_SECRET:}`、`app.cors.allowed-origins: ${CORS_ALLOWED_ORIGINS:}` **均无默认值**；`SPRING_PROFILES_ACTIVE=prod` 时缺少 `DB_USERNAME`/`DB_PASSWORD` 不会继承 `application.yml` 的 `root/123456`（已实测：不设 `DB_PASSWORD` 裸启 prod，MySQL 报 `Access denied for user 'root'@'localhost'` 且进程退出 code=1），缺少必填变量即启动失败（符合预期）。
- Compose 中 `${VAR:?提示}` 表示必填：`MYSQL_ROOT_PASSWORD`、`JWT_SECRET`（`DB_PASSWORD` 复用 `MYSQL_ROOT_PASSWORD`）。没准备 `deploy/.env` 时 `docker compose` 会直接报错并指出变量名。
- `deploy/.env.example` 里 `JWT_SECRET` 的占位值 `please-change-me` 故意不足 32 位：复制模板后若忘记替换，后端会启动失败（fail-fast），不会带着公开占位密钥上线；务必用 `openssl rand -base64 48` 生成真随机值。
- `DB_USERNAME` 可选覆盖为最小权限账号（需先在 MySQL 中手工创建，仅授予 `xm-blog.*` 的 DML 权限）；默认用 root 以便一键启动。

## 3. 快速部署

```bash
# 仓库根目录
cp deploy/.env.example deploy/.env
# 编辑 deploy/.env：改 MYSQL_ROOT_PASSWORD、JWT_SECRET、CORS_ALLOWED_ORIGINS（必要时 PUBLIC_PORT）
docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build
docker compose -f deploy/docker-compose.yml --env-file deploy/.env ps
```

- 首次启动顺序：`mysql` 初始化（建库 `xm-blog` → 导入 `manager.sql` 13 张表 + 种子数据）→ 健康后 `backend` 启动（Flyway 迁移 → 监听 9091）→ `/actuator/health` 变 `UP` → 健康后 `frontend` 启动（Nginx 80，映射到宿主机 `PUBLIC_PORT`）。
- 访问 `http://<宿主机IP>:<PUBLIC_PORT>`。
- **不要**在仓库里提交 `deploy/.env`；根 `.gitignore` 已包含 `deploy/.env`、`.env`、`.env.local`（与 `*.bak-*`）规则。
- **端口冲突提醒（Windows）**：Docker Desktop 自身的后台进程 `com.docker.backend.exe` 会监听 `8080`（uvicorn），此时 compose 默认的 `PUBLIC_PORT=8080` 会端口冲突且 Vite dev server 也会顺延到 8081。遇到时在 `deploy/.env` 里设置 `PUBLIC_PORT=8088`（或其他空闲端口）；`CORS_ALLOWED_ORIGINS` 不设置时 compose 默认值会跟随 `PUBLIC_PORT`（`http://localhost:${PUBLIC_PORT:-8080}`），若显式设置了 `CORS_ALLOWED_ORIGINS` 请同步改成新端口，否则经 Nginx 同源入口的 POST 会被 Spring CORS 判 403。
- 仅校验配置、不启动容器：`docker compose -f deploy/docker-compose.yml --env-file deploy/.env.example config`（不需要 Docker 守护进程，返回 0 即语法与插值通过）。
- 停止：`docker compose -f deploy/docker-compose.yml --env-file deploy/.env down`（保留数据卷）；`down -v` 会连同数据库与上传卷一起删除。

### 3.1 首次上线的账号处理

`manager.sql` 内置演示账号：`admin / admin`（管理员）、`zhangsan / 123456`、`lisi / 123456`。**生产环境必须改密**：

1. 首次登录后立即在「个人信息 / 修改密码」修改 `admin` 密码；或
2. 不导入种子数据，直接在数据库中插入自己的管理员（`admin.password` 存 BCrypt 哈希；新密码需满足 8–32 位且同时包含字母与数字）。
3. 不需要的演示用户（`zhangsan`、`lisi`）建议删除或封禁。

## 4. Nginx 分流规则

`deploy/nginx.conf` 是 `/etc/nginx/conf.d/default.conf` 的完整内容（`server {}` 块），核心是 SPA 页面路由与后端 API 共用根路径时的精确分流。

### 4.1 分流对照表

| 请求 | 命中 location | 去向 |
|---|---|---|
| `GET /` | `location = /` | 前端 `index.html` |
| `GET /login`、`/register` | `location = /login`、`= /register` | 前端 `index.html`（vue-router 登录/注册页） |
| `POST /login`、`POST /register` | 同上，`if ($request_method = POST) → 418 → error_page → @api_login_register` | 后端 `/login`、`/register`（保留 POST 方法与请求体） |
| `PUT /updatePassword` | `location = /updatePassword` | 后端 |
| `GET /home`、`/admin`、`/adminPerson`、`/password`、`/notice`、`/user`、`/category`、`/blog`、`/activity`、`/comment`、`/report`、`/403`、`/404`、`/front` | 各自 `location = …` | 前端 `index.html` |
| `GET /front/**`（`/front/home`、`/front/blogDetail`、`/front/user` …） | `location ^~ /front/` | 前端 `index.html` |
| `/user/selectPage` 等 | `location /user/` | 后端，URI 原样透传 |
| `/blog/…`、`/activity/…`、`/activitySign/…`、`/comment/…`、`/report/…`、`/category/…`、`/notice/…`、`/admin/…` | 对应前缀 `location /xxx/` | 后端 |
| `/collect/…`、`/likes/…`、`/follow/…`、`/files/…`、`/dashboard/…`、`/notification/…` | 对应前缀 `location /xxx/` | 后端 |
| `/assets/xxx-hash.js` 等 | `location ^~ /assets/`（`expires 30d`） | 静态文件（不存在则 404） |
| `/favicon.ico` | `location = /favicon.ico`（`expires 30d`） | 静态文件 |
| `/index.html` | `location = /index.html`（`expires -1`） | 静态文件 |
| 其它未命中路径（如 `/unknown/deep/path`） | `location /`（`try_files $uri $uri/ /index.html`） | 存在的真实文件；否则回退 `index.html`（由前端 404 组件渲染） |

### 4.2 同名冲突为何不打架

- nginx 选址优先级：**精确匹配 `=`** > 最长前缀 `^~` / 普通前缀 > 正则；本配置没有正则 location，因此不会出现正则抢走请求的情况。
- `location = /user`（精确）只匹配 URI 恰为 `/user` 的请求（查询串不参与匹配）；`/user/selectPage`、`/user/selectById/1` 等带子路径的请求命中 `location /user/` 前缀，被反代到后端。`/blog`、`/activity`、`/notice`、`/report`、`/admin`、`/comment`、`/category` 同理。
- `/activitySign/selectPage` 同时满足 `/activity/`？不——它以 `/activitySign/` 开头，不匹配 `/activity/`（`/activity/` 要求斜杠紧跟 `activity`），最长前缀命中 `location /activitySign/`。
- `/files/xxx.png` 走 `location /files/` 反代到后端（后端 `FileController` 直出图片），不会被任何静态资源规则拦截。
- `/login`、`/register` 的 GET（页面）与 POST（接口）冲突：`if ($request_method = POST) { return 418; }` + `error_page 418 = @api_login_register;`。命名 location 保留原始方法、请求体与查询串，且继承 server 级 `proxy_set_header` 等配置；非 POST 请求直接 `try_files /index.html =404;` 返回页面。

### 4.3 反代公共配置

- server 级声明并自动继承到各反代 location：`proxy_http_version 1.1`、`proxy_set_header Host $host`、`X-Real-IP $remote_addr`、`X-Forwarded-For $proxy_add_x_forwarded_for`、`X-Forwarded-Proto $scheme`、`X-Forwarded-Host $host`；`proxy_connect_timeout 5s`、`proxy_send_timeout 60s`、`proxy_read_timeout 60s`。
- 上游用 `set $backend_origin "http://backend:9091";` + `resolver 127.0.0.11 valid=10s ipv6=off;`：在请求时通过 Docker 内置 DNS 解析服务名 `backend`，backend 容器重建换 IP 后无需重启 nginx。**在宿主机直接跑 nginx 时**，删掉 `resolver` 行并把 `$backend_origin` 改为 `http://127.0.0.1:9091`、`root` 改为本机 `dist` 路径。
- `client_max_body_size 21m;` 与后端 `max-file-size/max-request-size: 20MB` 对齐（留 1MB 余量）。
- `gzip on`（`gzip_proxied any`），对文本/JSON/JS/CSS/SVG/woff2 压缩。
- 缓存：`/assets/` 与 `/favicon.ico` 用 `expires 30d`；`index.html` 与各 SPA 精确路由用 `expires -1`（等价 `Cache-Control: no-cache`），保证发版后立即拿到新入口。各 location 内**没有** `add_header`，避免覆盖 server 级安全头的继承。
- 安全头：`X-Content-Type-Options: nosniff`、`X-Frame-Options: SAMEORIGIN`、`Referrer-Policy: no-referrer`；可选 CSP 以注释给出（wangEditor / Element Plus 需要 `'unsafe-inline'` 样式，请确认后再启用）。
- `/actuator/health`：默认不通过 nginx 暴露（`location = /actuator/health` 以注释形式给出，仅允许内网网段访问）。backend 的 9091 端口也不发布到宿主机；健康检查在容器内直连 `127.0.0.1:9091`。

## 5. HTTPS

Compose 只发布 HTTP 端口（`PUBLIC_PORT → frontend:80`）。生产 HTTPS 二选一，前端无需改动（生产构建走同源相对路径）：

### 方案 A：云 SLB / 负载均衡终止 TLS（推荐）

1. 在 SLB 申请/上传证书，配置 443（HTTPS）监听，后端服务器指向 `<宿主机IP>:<PUBLIC_PORT>`（HTTP）。
2. 健康检查指向 `http://<宿主机IP>:<PUBLIC_PORT>/`（返回 200 即静态首页可用）。
3. SLB 回源需透传 `Host`、`X-Forwarded-Proto: https`、`X-Forwarded-For`；`deploy/.env` 中 `CORS_ALLOWED_ORIGINS` 改为 `https://your-domain.example`。
4. 可选：SLB 上配置 80 → 443 的 301 跳转。

### 方案 B：宿主机 Nginx / Caddy 终止 TLS

1. 宿主机安装 nginx 与 certbot（或 Caddy 自动证书），监听 443 并加载证书。
2. 站点 `location /` 反代到 `http://127.0.0.1:${PUBLIC_PORT}`（例如 8080）；设置 `proxy_set_header Host $host; X-Real-IP $remote_addr; X-Forwarded-For $proxy_add_x_forwarded_for; X-Forwarded-Proto https;`，以及 `client_max_body_size 21m;`。
3. 上传是大文件/富文本图片，建议在宿主 Nginx 上也保留 `proxy_read_timeout 60s` 与 `gzip` 设置（或直接交给容器内 Nginx 处理 gzip）。
4. 证书续期：certbot 自动续期并 reload nginx；启用 80 → 443 跳转（保留 `/.well-known/acme-challenge/` 用于签发）。

> 启用 HTTPS 后检查 `PUBLIC_BASE_URL`（若设置）为 `https://` 且前端无写死 `http://` 的资源地址，避免混合内容告警。

## 6. 备份与恢复

### 6.1 数据库（MySQL）

```bash
# 备份（--single-transaction 不锁表；--databases 让备份里带 CREATE DATABASE/USE 语句）
mkdir -p backup
docker exec buzhihu-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysqldump -uroot --single-transaction --routines --triggers --databases "xm-blog"' > backup/xm-blog-$(date +%F).sql

# 恢复（会覆盖同名表；恢复前先停 backend 或确认无写入）
docker compose -f deploy/docker-compose.yml --env-file deploy/.env stop backend
docker exec -i buzhihu-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot' < backup/xm-blog-2026-12-30.sql
docker compose -f deploy/docker-compose.yml --env-file deploy/.env start backend
```

### 6.2 上传文件（命名卷 `buzhihu_uploads` → `/app/files`）

```bash
# 备份
docker run --rm -v buzhihu_uploads:/data -v "$PWD/backup":/backup alpine tar czf /backup/uploads-$(date +%F).tar.gz -C /data .

# 恢复
docker run --rm -v buzhihu_uploads:/data -v "$PWD/backup":/backup alpine tar xzf /backup/uploads-2026-12-30.tar.gz -C /data
```

> 建议：定时任务每日全量备份、异地/异盘保存、保留 7–30 天、至少完成一次恢复演练；数据库与上传目录取同一时间点备份；恢复后抽查前台图片与登录/列表接口。

## 7. 升级与迁移

- **Flyway 自动迁移**：`buzhihu_project/springboot/src/main/resources/db/migration/` 下的版本脚本在后端启动时自动执行（V1 基线建表、V2 安全升级）。`baseline-on-migrate: true` + `baseline-version: 1`：
  - 空库：按顺序执行 V1、V2…；
  - 已有旧表（旧库或已导入 `manager.sql`）：自动把版本 1 记为 baseline（不重复执行 V1），再执行 V2 及之后版本；
  - **不要**手工改表后期待 Flyway 自动对齐；迁移失败会中止启动，先修复数据再重启。
- **升级步骤**：
  1. `git pull` 拿到新代码；
  2. 备份数据库与上传卷（第 6 节）；
  3. 检查旧库是否有重复数据——V2 会创建唯一索引 `uk_user_username`（`user.username`）与 `uk_category_name`（`category.name`），并新增 `token_version` 列与若干普通索引；重复数据会导致迁移失败并中止 backend 启动：
     ```sql
     SELECT username, COUNT(*) c FROM `user` GROUP BY username HAVING c > 1;
     SELECT name, COUNT(*) c FROM `category` GROUP BY name HAVING c > 1;
     ```
     先清理/改名重复项（或合并）后再升级；完整变更以 `springboot/src/main/resources/db/migration/V2__security_upgrade.sql` 为准。
  4. `docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build`（只重建有变化的镜像；数据卷保留）；
  5. 观察 `backend` 日志里的 Flyway 迁移记录与启动结果，检查 `docker compose ... ps` 健康状态；
  6. 按第 9 节冒烟。
- **回滚**：代码回退到上一个 tag/commit 后重新 `up -d --build`。注意 Flyway 迁移脚本对已执行的库不会再回滚——若新版本包含破坏性 DDL，需用升级前的备份恢复数据库；因此升级前的备份是硬要求。
- **旧库导入 `manager.sql` 的注意**：`manager.sql` 会 `DROP TABLE IF EXISTS` 并重建 13 张表，只适合初始化空库/演示；生产升级不要重导它。

## 8. 日志与监控

- Compose 已为每个服务配置 `json-file` 日志轮转：`max-size: 10m`、`max-file: 3`。
- 查看日志：`docker compose -f deploy/docker-compose.yml --env-file deploy/.env logs -f backend`（或 `mysql` / `frontend`）。
- 健康检查：
  - mysql：`mysqladmin ping`（通过 `MYSQL_PWD` 环境变量传密码）；
  - backend：`bash -c 'exec 3<>/dev/tcp/127.0.0.1/9091 && printf "GET /actuator/health HTTP/1.0\r\nHost: localhost\r\n\r\n" >&3 && grep -q "\"status\":\"UP\"" <&3'`（依赖 `spring-boot-starter-actuator`，仅暴露 `health` 且 `show-details: never`，免 JWT）；
  - frontend：`wget -q -O /dev/null http://127.0.0.1/`（BusyBox wget）。
- 外部探活：`curl -fsS http://<宿主机IP>:<PUBLIC_PORT>/` 返回 200 即前端可用；后端端口不对外，需经内网或 `docker exec` 检查。
- 关键指标建议：容器健康状态、磁盘占用（`mysql_data`、`uploads` 卷）、5xx 比例、登录失败次数；生产可再接入外部 Uptime 与日志采集。

## 9. 上线冒烟清单（首次部署后逐项确认）

- [ ] `docker compose ... ps` 三个服务均为 `healthy`/`running`；
- [ ] `GET http://<host>:<PORT>/` 返回 200 且为前端页面；
- [ ] 直接刷新 `/login`、`/register`、`/front/home`、`/home`（深链刷新）不 404；
- [ ] `admin / admin` 能登录后台（**立即改密**）；`zhangsan / 123456` 能登录前台；
- [ ] 前台首页/博客详情/活动/公告加载正常，搜索结果返回（标题/正文关键词）；
- [ ] 发一篇博客（含富文本）、上传一张图片（≤20MB，jpg/png 等）成功并能在页面显示；
- [ ] 点赞/收藏/评论/回复/报名/举报各操作一次，通知未读角标变化正常；
- [ ] 后台看板、用户管理、举报处理可用；
- [ ] 修改密码后旧 token 立即失效（旧页面下一次请求被要求重新登录）；
- [ ] `docker compose ... logs backend` 中 Flyway 迁移成功、无报错；`prod` profile 下无 SQL 打印；
- [ ] 上传目录与数据库重起容器后数据仍在（`docker compose ... restart` 后复查）；
- [ ] 备份命令产出非空 SQL/压缩包，并完成一次恢复演练（可在测试环境）。

## 10. 常见问题（排障）

| 现象 | 排查方向 |
|---|---|
| `docker compose` 报 `required variable ... is missing` | 未带 `--env-file deploy/.env` 或 `deploy/.env` 未创建/缺字段；从 `deploy/.env.example` 复制并填写必填项 |
| backend 启动失败，日志提示 JWT 密钥过短/为空 | `JWT_SECRET` 至少 32 字节随机串；`SPRING_PROFILES_ACTIVE=prod` 下必须显式提供 |
| backend 启动失败，Flyway 报错唯一键冲突/重复数据 | 旧库有重复用户名等数据，按第 7 节先查重清理，再从备份恢复后重试 |
| backend 一直 `unhealthy`、frontend 未启动 | 看 `docker compose ... logs backend`：多为数据库连接失败（`MYSQL_ROOT_PASSWORD` 改了但旧数据卷里密码还是旧的）或 Flyway 失败。**修改 `MYSQL_ROOT_PASSWORD` 只对首次初始化生效**；已有卷需进库改密码或 `down -v` 重新初始化（后者清空数据） |
| 页面能开但接口全部 502 | backend 未启动/不健康；`docker compose ... ps`、`logs backend` 查看；Nginx 通过 Docker DNS 解析 `backend:9091`，确认 backend 与 frontend 在同一默认网络 |
| 页面刷新 404 | 访问路径不在 `deploy/nginx.conf` 的 SPA 路由列表；确认部署的是最新 `nginx.conf` 镜像（`up -d --build` 重新构建 frontend），并核对前端路由是否新增 |
| 接口返回 413 | 上传超过 `client_max_body_size 21m`；后端单文件上限 20MB |
| 接口返回 405 | `/login`、`/register` 仅 POST 走后端，`/updatePassword` 仅 PUT；检查请求方法与 Nginx 配置是否被改动 |
| 登录成功后刷新丢失登录态 | 检查浏览器 cookie/localStorage、是否跨域访问（应通过同一域名 + Nginx 同源）；`CORS_ALLOWED_ORIGINS` 与实际访问源不一致 |
| `npm ci` 报 lockfile 不同步 | `package.json` 与 `package-lock.json` 不一致；在 `buzhihu_project/vue` 下重新 `npm install` 生成锁文件后再构建 |
| 镜像构建时 `mvn` 很慢或依赖下载失败 | 构建阶段需要访问 Maven 仓库；默认已通过 `deploy/maven-settings.xml` 把 `central` 镜像到阿里云公共仓库并挂载 BuildKit 依赖缓存。若网络无法访问阿里云，可修改/删除该文件的 mirror（同时调整 `backend.Dockerfile` 的 `-s` 参数）或为构建环境配置代理；改代码后重建依赖缓存仍保留在 BuildKit cache 中 |
| 页面图片不显示 | `uploads` 卷未挂载或为空的首次启动；`/files/xxx` 是否命中 `location /files/` 反代；`PUBLIC_BASE_URL` 设置是否与访问地址一致；种子演示图（`1697438073596-avatar.png`、`1744708788527-bingyin.jpg`）已预置进 backend 镜像 `/app/files`，compose 首次创建空卷会复制，非 compose 部署请自行把 `buzhihu_project/files/` 下这两张图放到 `UPLOAD_DIR` 或直接设置 `UPLOAD_DIR` 指向该目录 |

## 11. 安全上线检查清单

- [ ] `deploy/.env` 中 `MYSQL_ROOT_PASSWORD`、`JWT_SECRET` 为随机强值，且未提交到版本库/未外发；
- [ ] `CORS_ALLOWED_ORIGINS` 为实际对外地址（不要留 `*` 或示例域名）；
- [ ] 已修改 `admin` 默认密码、禁用/删除演示账号；
- [ ] 对外仅开放 HTTPS 443（及可选 80 跳转）；不暴露 3306、9091 到公网；
- [ ] `/actuator` 未通过 Nginx 对外暴露（默认注释块保持关闭或仅内网 allow）；
- [ ] 已配置每日备份与异地留存，并做过恢复演练；
- [ ] 开启外部探活与日志轮转；关注磁盘余量与登录失败次数；
- [ ] 如启用 CSP：先在浏览器控制台确认无违规再打开，避免富文本编辑器/内联样式被拦截；
- [ ] 升级前已查重（唯一索引风险）并完成备份。
