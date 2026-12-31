# AGENTS.md · buzhihu_project

## 这是什么

「不止乎」内容社区（博客 + 活动），课设级：**Spring Boot 3.5.16 / Java 17 / Maven** 后端 + **Vue 3.5.48 / Element Plus 2.14.10 / Vite 7** 前端 + MySQL 8.4。闭环：内容创作 → 互动 → 运营 → 治理 → 后台看板。

## 关键路径（注意两层同名目录）

```text
D:\DSH\DSH_project\buzhihu_project\        ← 仓库根（Git 根）：AGENTS.md、manager.sql、README.md、deploy/、.github/
└─ buzhihu_project\                        ← 工程根
   ├─ springboot\  后端，端口 9091（application.yml:2），jwt 拦截器挂在 /** 但有一批白名单（WebConfig）
   └─ vue\         前端，Vite 开发端口 8080（vite.config.js:25），history 路由（src/router/index.js）
```

## 怎么跑

1. 数据库二选一：
   - **空库交给 Flyway**：建库 `xm-blog`（utf8mb4）后直接启动后端，Flyway 按 `V1 → V2 → V3 → V4 → V5` 建表/升级（无种子数据）；生产空库可另用 `ADMIN_BOOTSTRAP_USERNAME` / `ADMIN_BOOTSTRAP_PASSWORD` 引导首个管理员。
   - **本地演示导入种子**：新建库后导入仓库根 `manager.sql`（V1–V3 快照：13 张表 + V1–V3 全部索引 + 种子数据；**不含** V4 的 `report.pending_key`/`notice.content TEXT`/4 个索引与 V5 的删索引），**首次启动后端需设 `SPRING_FLYWAY_BASELINE_VERSION=3`**（让 Flyway 把快照记为 V3 基线，避免重放 V2 报重复列），随后 Flyway 自动执行 V4、V5；或直接用 `docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.dev.yml up -d --build`（dev 覆盖文件已设该变量）。
   - 已有旧库升级不要重导 `manager.sql`，交给 Flyway 执行 V2→V5 中尚未应用的迁移（如 V4、V5）。
2. 后端 `cd buzhihu_project/springboot && mvn spring-boot:run`（或 IDEA 跑主类）→ 9091；`mvn test` / `mvn -B verify` 可跑 `src/test` 下 35 个测试类、364 项测试（JUnit 5 + Mockito）。
3. 前端 `cd buzhihu_project/vue && npm ci && npm run dev` → 8080（`package.json` 有 `dev` / `build` / `preview` / `serve`，`serve` 为 `vite` 等价别名）；`npm run build` 产出 `dist/`，`npm run preview` 本地预览。

## 硬约束

- **旧路径作废**：历史文档写 `C:\Users\lefan\DSH_project\buzhihu_project\buzhihu_project`——已整体迁到 `D:\DSH\DSH_project\`，照抄旧路径必断。
- 开发端口：后端 9091（`springboot/src/main/resources/application.yml:2`），前端 Vite dev server 8080（`vue/vite.config.js:25`，代理 `/login` 等 API 前缀到 `http://localhost:9091`）；前端 API 基址取 `VITE_API_BASE_URL`（`vue/src/utils/request.js`，默认留空 = 同源相对路径，开发由 Vite 代理转发），改端口别只改 request.js。
- 库名 `xm-blog` 出现在 `application.yml` 的 JDBC URL、`deploy/docker-compose.yml` 的 `MYSQL_DATABASE`/`DB_URL` 与 `manager.sql` 使用说明中，改名需同步。
- jwt 拦截器 `addPathPatterns("/**")`，但 `/`、`/login`、`/register`、`/files/**`、`/actuator/health` 与一批只读前台接口在 exclude 名单里——加接口时先看 `WebConfig.java`。
- **活动权限矩阵（方案甲）**：**活动发布/编辑/删除仅管理员**——`POST /activity/add`、`PUT /activity/update`、`DELETE /activity/delete/{id}`、`DELETE /activity/delete/batch` 由 `JwtInterceptor.requireAdmin()` 统一要求 `ADMIN`（`ActivityService` 四个写方法开头 `requireAdmin()` 兜底，匿名 401、普通用户 403）；普通用户只可浏览活动、报名/取消报名（`/activitySign/**` 与 `/activity/select*`、`updateReadCount` 不变）。管理员新建活动必须提供 `userId`，须为存在、未被封禁的 `USER`（拒绝管理员账号）；管理端编辑若传 `userId` 同样须为有效 `USER`，不传则保持原归属。契约回归：`ActivityPermissionContractTest`（MockMvc 全链路 11 例）+ `ActivityServiceTest`。**旧的「普通用户可发活动」测试与说法都是错的，已废弃**。
- **内容作者归属（博客）**：普通用户发布博客时作者强制为本人（请求里的 `userId` 被忽略），普通用户编辑不能转移归属；管理员在管理端新建/编辑博客必须选择一名普通用户作者（`userId` 必填，须为存在、未被封禁的 `USER`），管理端编辑不传 `userId` 则保持原归属。前端 `vue/src/views/manager/Blog.vue`、`Activity.vue` 已加「发布人」下拉（数据来自 `/user/selectAll`，过滤封禁用户）；`ActivityMapper.xml` 的 `updateById` 已支持更新 `user_id`。
- 生产 Compose 不挂载 `manager.sql`、不自动导入种子数据（`admin/admin`、`zhangsan/123456`、`lisi/123456` 仅本地演示）；`deploy/.env` 含真实密码/密钥，不要提交到 git。**首个管理员引导**：`ADMIN_BOOTSTRAP_USERNAME` / `ADMIN_BOOTSTRAP_PASSWORD`（同时设置才生效，仅当 `admin` 表为空时由 `AdminBootstrapRunner` 创建并走 `AdminService.add` 的强度校验，已有管理员则忽略；只设一个会启动报错；创建成功后从 `.env` 移除并重建 backend）。生产不要用 `manager.sql` 或公开注册接口创建管理员。
- **可信代理与容器子网**：`TRUSTED_PROXIES` 支持逗号分隔的精确 IP 或 IPv4 CIDR（IPv6 仅精确，勿填 `0.0.0.0/0`）；`deploy/docker-compose.yml` 让三服务加入固定子网 `buzhihu`（`COMPOSE_SUBNET`，默认 `172.31.0.0/24`）并把 `TRUSTED_PROXIES` 默认为 `${TRUSTED_PROXIES:-172.31.0.0/24}`，因此默认即可按真实客户端 IP 限流；修改 `COMPOSE_SUBNET` 时同步改 `TRUSTED_PROXIES`。`DB_URL` 在 compose 中为 `${DB_URL:-容器内 mysql 串（sslMode=REQUIRED）}`，外部/托管数据库在 `.env` 覆盖 `DB_URL`（保留 TLS 参数、不要开 `allowMultiQueries`）。
- **迁移前预检**：`FlywayPrecheckConfig` 在 Flyway 迁移前检查 `report` 表是否存在 `status=0` 的重复 `(user_id,module,fid)` 待处理举报；有重复时启动即失败并给出重复组数与处理指引，先按 `deploy/preflight/v4_report_duplicates.sql` 排查/清理（每组保留最新一条，其余置 `status=1`/`handle_result='DUPLICATE'`）。V4 建 `report.pending_key`/`uk_report_pending` 并扩 `notice.content` 为 TEXT、建 4 个索引；**V5 删除 V4 多建的 `activity_sign.idx_activity_sign_activity`**（已被 `uk_activity_user(activity_id,user_id)` 左前缀覆盖）。`manager.sql` 仍是 V3 快照，不补 V4/V5 结构。
- **Nginx 限流与 TLS 头（P2-15）**：`deploy/nginx.conf` 对 `POST /login`、`POST /register` 按 `$binary_remote_addr` 限流（`limit_req_zone` 10r/s，`burst=20 nodelay`，超限 429，GET 页面/静态资源不受影响）；容器 Nginx 仅监听 HTTP 80，HSTS 只在终止 TLS 的前置 SLB/宿主 Nginx 上配置（配置里仅注释），CSP 仍为注释（另有 Report-Only 建议）；前置代理后若要按真实 IP 限流，只信任明确代理网段，不要用 `set_real_ip_from 0.0.0.0/0`。
- **Compose 容器加固（P2-15）**：三服务均 `security_opt: ["no-new-privileges:true"]` + `mem_limit`/`pids_limit`；`backend` 非 root（`appuser`）且 `cap_drop: ["ALL"]`；`frontend` 保留 Nginx 启动所需 `CHOWN/SETGID/SETUID/NET_BIND_SERVICE`；`mysql` 保留官方入口脚本权限、不做 `cap_drop`；未启用 `read_only`（Nginx 入口脚本、`/var/cache/nginx`、pid 仍需可写）。
- **JDBC/TLS（P2-16）**：`application.yml` 本地默认串已移除 `allowMultiQueries`（保留 `useSSL=false` 仅限本地 dev）；`deploy/docker-compose.yml` 的 `DB_URL` 默认是容器内 `mysql:3306/xm-blog`（`sslMode=REQUIRED`、不带 `allowMultiQueries`），可由 `.env` 的 `DB_URL` 覆盖；非 Compose 生产部署必须显式提供 `DB_URL` 并启用 TLS（如 `sslMode=VERIFY_CA&trustCertificateKeyStoreUrl=...` 或 `sslMode=REQUIRED`），任何环境不要重新开启 `allowMultiQueries`。
- `node_modules/`、`files/`、`*.zip` 是依赖/素材，不作为修改目标。

## 已知坑

- 同目录 `会话交接摘要.md` 是历史交接记录（可能已过时，涉及技术栈/测试/脚本的描述以当前代码为准）。
- **不要重导 `manager.sql` 来升级已有库**：它会 DROP 并重建 13 张业务表（丢数据），且与 `flyway_schema_history` 不一致；结构升级交给 Flyway（V2→V5 中尚未应用的迁移，如 V4、V5）。新库用 Flyway（V1→V5）或导入 `manager.sql`（V1–V3 快照；首次启动设 `SPRING_FLYWAY_BASELINE_VERSION=3`，随后 Flyway 自动执行 V4、V5）。
- 后端 `prod` profile 的 `DB_URL`：非 Compose 部署必须在环境变量中显式提供（`application-prod.yml` 未覆盖 `spring.datasource.url`，不设会回退本地 `localhost:3306` 默认）；Compose 已在环境中提供容器内默认串（`${DB_URL:-...}`），对接外部数据库时在 `.env` 覆盖 `DB_URL`；生产应使用 TLS 写法、不要带 `allowMultiQueries`；`MYSQL_ROOT_PASSWORD`、`JWT_SECRET` 在 compose 中必填（`DB_PASSWORD` 直接复用 `MYSQL_ROOT_PASSWORD`）。
- 仓库根 `.gitignore` 忽略 `.env.*` 并保留 `!.env.example`；`.dockerignore` 排除前端构建期环境文件（`vue/.env.production`、`vue/.env.development`）。
