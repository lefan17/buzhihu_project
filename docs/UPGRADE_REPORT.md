# 「不止乎」项目升级与验收报告

> 日期：2026-12-30　分支：`upgrade/prod-hardening`　代码提交：`98e2f2e`（升级主体；本报告为后续 docs 提交，以 HEAD 为准）
> 交付形态：代码 + 部署配置 + 测试证据 + 本报告（本地提交，未推送 GitHub）

## 1. 结论（TL;DR）

**PASS（风险：低–中）**：项目从「课设级、无法安全上线」升级为「Spring Boot 3.5.16 + Vue 3 + Docker 部署」的可交付状态。

- 后端：Spring Boot 2.5.9 / Java 8 → **Spring Boot 3.5.16 / Java 17**，补默认配置、JWT 角色校验、改密失效、登录限流、统一校验与异常、Flyway 迁移、生产 profile。
- 前端：Vue 2.6 / Element UI / Vue CLI → **Vue 3.5 / Element Plus 2.14 / Vite 7.3**，重做路由守卫、axios 封装，修复迁移回归。
- 部署：新增 Dockerfile ×2、docker-compose、nginx、.dockerignore、GitHub Actions CI、`docs/DEPLOY.md`。
- 验证：后端子代理 **80/80** 通过；Lead 独立脚本对「种子库 + 升级 jar」**69/69** 通过；前端 `npm run build` exit 0；无头浏览器 E2E 管理端 10 页 + 前台 10 页全部渲染正常（遍历日志 19 页：管理端 9 + 前台 10；管理端首页 `/home` 登录后另测）、匿名守卫 3 条正确；本轮发现并修复 1 个真实回归（ActivityList 未注册 Footer）后复验通过。
- 未验证（如实声明）：Docker 镜像未实际构建（本机 Docker daemon 未启动）；wangEditor 正文输入/上传/保存未做点击级 E2E（API 层已测）；推送 GitHub 未执行。

## 2. 背景与过程

1. 初检（全量盘点 85 个 Java 文件、34 个 .vue、13 张表、前台 10 个页面）结论：功能闭环完整，但 Java 8 / Spring Boot 2.5.9 / Vue 2 / Element UI 已于 2024 年相继 EOL，且存在默认口令、JWT 不校验角色、改密后旧 token 仍有效、越权与 Mass Assignment、MySQL 8 认证不兼容、CORS 通配、无部署配置等问题（详见 `docs/` 下早期体检结论与 `_audit/` 审计记录）。
2. 用户批准「方案 C：升级 + 生产加固 + 部署配置」。
3. 分曹 3 臂并行（后端 / 前端 / 部署文档），Lead 负责集成验收、独立回归与 E2E，收口前由 fresh 门下复核。

## 3. 交付内容

### 3.1 后端（`buzhihu_project/springboot`）

| 类别 | 内容 |
|---|---|
| 框架 | Spring Boot **3.5.16**、Java 17、mybatis-spring-boot-starter **3.0.5** + PageHelper 2.1.1（非 mybatis-plus）、MySQL Connector/J；另引入 java-jwt 4.6.2、hutool 5.8.48、jsoup 1.24.1、flyway-core/flyway-mysql、actuator、validation（`pom.xml`） |
| 配置 | `application.yml` 改环境变量占位（DB_URL/DB_USERNAME/DB_PASSWORD/JWT_SECRET/CORS_ALLOWED_ORIGINS/PUBLIC_BASE_URL）；新增 `application-prod.yml`（关闭 SQL 日志、Flyway 基线 1、`jwt.secret: ${JWT_SECRET:}`、`cors.allowed-origins: ${CORS_ALLOWED_ORIGINS:}`） |
| 安全 | `JwtInterceptor` 按角色校验（ADMIN 接口不再被 USER 穿透）、白名单收紧、仅 query 传 token 拒绝；`PasswordUtils`（BCrypt）；`LoginAttemptService`（登录失败限流）；改密后旧 token 失效；`/user/selectById`、博客/评论/活动写接口的归属校验 |
| 校验 | 7 个 DTO（ActivityAdd/Update、BlogAdd/Update、CommentAdd/Update、RegisterDTO）+ jakarta validation；全局异常处理；分页上限 50；XSS 消毒（Jsoup，评论/举报等） |
| 业务修复 | 评论 rootId/pid 服务端推导并校验目标存在；举报去重；活动报名名额/状态/时间校验（满员 5008）；报名取消回补；Mass Assignment 字段忽略（readCount/userId/date） |
| 文件上传 | 白名单 + 魔数校验 + 大小限制，拒绝 txt/伪造 png/zip，返回可公开访问 URL |
| 数据库 | `resources/db/migration/V1__baseline.sql`（13 表基线）、`V2__security_upgrade.sql`（user/admin 增加 `token_version` + 2 个唯一索引 + 6 个普通索引，共 8 个） |
| 文档 | 后端升级报告 `_audit/backend_upgrade_report.md` |

### 3.2 前端（`buzhihu_project/vue`）

| 类别 | 内容 |
|---|---|
| 版本 | Vue 3.5.48、vue-router 4.6.5、element-plus 2.14.10、@element-plus/icons-vue 2.3.2、axios 1.23.0、@wangeditor/editor 5.1.23、vite 7.3.8、@vitejs/plugin-vue 6.1.2、terser 5.51.4 |
| 构建 | `vue.config.js`/`babel.config.js`/`public/index.html` 删除；新增 `vite.config.js`（@ 别名、8080、正则代理全部 API 前缀至 9091、HTML 直出）、`vue/index.html`；scripts：dev/build/preview/serve |
| 入口 | `main.js` createApp + ElementPlus(zh-cn) + 16 图标 + `$request/$baseUrl/$message/$confirm`；`request.js` 读 `import.meta.env.VITE_API_BASE_URL || ''`，401/5007 统一处理 |
| 路由 | `router/index.js` createWebHistory；匿名守卫（`/front/person` `/front/newBlog` `/front/myReports` `/front/follow` → `/login?redirect=…`）；`/:pathMatch(.*)*` 404 |
| 组件迁移 | 34 个 .vue 中改 27 个：插槽/`.sync`/`.native`/`/deep/`、el-submenu、el-radio、日期格式、图标组件、wangEditor 5、$set/beforeDestroy 等清理 |
| E2E 回归修复 | `src/components/ActivityList.vue` 模板使用 `<Footer />` 未注册 → 加 `import Footer from './Footer.vue'` + `components: { Footer }` |
| 构建产物 | `dist/assets` 52 个文件 ≈ 6.11 MiB（6,409,073 bytes）；整个 `dist` 共 54 个文件 7.44 MiB（另含 `index.html`、`favicon.ico`）。主包 1,108.00 kB、BlogDetail 1,010.74 kB、style 812.27 kB（gzip 后约 353/323/274 kB；已按路由拆分） |
| 文档 | 前端升级报告 `_audit/frontend_upgrade_report.md` |

### 3.3 部署与文档

- `deploy/backend.Dockerfile`（多阶段，JDK 17 运行）、`deploy/frontend.Dockerfile`（node 构建 + nginx）、`deploy/docker-compose.yml`（mysql 8 + backend + frontend，健康检查/依赖顺序/卷）、`deploy/nginx.conf`（静态资源 + `/files/` 与 API 反代到 backend:9091 + history fallback）、`deploy/.env.example`、`.dockerignore`
- `.github/workflows/ci.yml`（后端 Java 17 + mvn、前端 Node + build）
- `README.md` 重写（运行/构建/测试/Docker/环境变量/目录结构）；`docs/DEPLOY.md`（21.7 KB：本地、Docker、反向代理、环境变量、Flyway、排障、上线检查）
- `.gitignore` 追加 `_audit/`、`_m2repo/`、`dist/`、`*.bak-*`、`deploy/.env` 等

### 3.4 功能模块盘点与合理性评估

**功能闭环**：内容创作（博客/分类/标签/封面/搜索）→ 互动（评论与回复、点赞、收藏、关注、动态）→ 运营（活动发布/报名/名额/公告/通知）→ 治理（举报与后台处理、管理员管理）→ 后台看板（用户/博客/活动/评论/报名/点赞/收藏/举报统计、近 7 日新增、分类文章数）。16 个 Controller、13 张业务表、15 个实体类/VO；前台 10 个页面 + 后台 12 个页面（含 403.vue）+ 公共组件（Comment/ActivityList/Footer 等）。

| 模块 | 后端 | 前台/后台 | 合理性评价 |
|---|---|---|---|
| 账号与鉴权 | `UserController`、`AdminController`、`WebController`（登录/注册/改密/资料） | `/login`、`/front/person`、后台 `AdminPerson`/`Password` | 完整；原实现存在默认口令、MD5 无盐、JWT 不验角色、改密不失效旧 token、`/user/selectById` 越权 → 本次修复 |
| 博客 | `BlogController`（增删改查/我的/用户/点赞/收藏/关注流/置顶/推荐/详情；搜索走列表接口） | `Home`、`BlogDetail`、`NewBlog`、`Person`、`User`、`Search` | 完整；原实现存在 Mass Assignment（readCount/userId/date）、上传任意文件、详情富文本 XSS → 本次修复 |
| 分类/标签 | `CategoryController` + 文章标签字段 | 后台 `Category`、前台筛选 | 完整；分类为后台维护 + 前台筛选，标签为逗号串，满足课设规模；若生产化可拆标签表 |
| 评论/回复 | `CommentController`（增删改查/按用户/分页/计数，树形 rootId/fid） | `Comment.vue` 富文本 + 列表 | 完整；原 rootId 由客户端传入可越权串联 → 本次改服务端推导并校验目标 |
| 点赞/收藏/关注 | `LikesController`、`CollectController`、`FollowController`、`NotificationController` | 详情页操作、`Follow`、`Person` 标签页 | 完整；关注动态/通知已有接口；未见严重缺陷 |
| 活动 | `ActivityController`、`ActivitySignController` | `Activity`、`ActivityDetail`、`Person` 我报名的活动 | 完整（发布/报名/取消/名额/结束状态）；原实现无名额校验 → 本次补齐：发布/更新校验结束不早于开始（`ActivityService.java:140`）、报名校验「已结束」与名额上限（满员 5008、原子预占、取消回补）；报名不校验「未开始」属沿用原设计 |
| 公告 | `NoticeController` | 前台顶部公告、后台 `Notice` | 完整 |
| 举报治理 | `ReportController` | `MyReports`、后台 `Report` | 原实现可无限重复举报 → 本次加去重 |
| 文件 | `FileController`（上传/下载/静态 `/files/**`） | 头像/封面/富文本图片 | 原实现任意文件类型可上传 → 本次白名单 + 魔数 + 大小限制；仍为本地磁盘存储 |
| 后台看板 | `DashboardController` | 后台 `Home` | 完整（8 项计数 + 近 7 日新增 + 分类文章数） |

**仍属课设级/未纳入本次改造的局限（不影响上线，供后续迭代）**：角色仅 ADMIN/USER 两级，无找回密码/邮件验证；无 Elasticsearch 全文检索；单机本地文件存储与进程内登录限流；管理端 admin 头像占位显示「加载失败」；前端富文本 E2E 仅到渲染层。整体评价：**功能完整、结构合理、代码分层清晰（controller/service/mapper/entity），适合作为课设闭环交付；生产化短板集中在安全、配置、部署与依赖版本，本次已补齐。**

## 4. 验证证据

| 验证项 | 方式 | 结果 | 证据位置 |
|---|---|---|---|
| 后端初版回归 | 子代理独立脚本（空库 Flyway / manager.sql 种子库 / HTTP+DB 探针） | **80/80** | `_audit/backend_upgrade_report.md` |
| 后端独立复验 | Lead 重写一套脚本（`lead_verify.ps1`，全新 `xm_blog_lead` 库 + 升级 jar 19093 端口） | **69/69**（首轮 3 FAIL 均为脚本自身 bug，修正断言后全过） | `_audit/lead_verify.ps1`、`_audit/lead_verify_run.log` |
| 独立复验明细 | 弱口令/重复名/强制角色降级；改密后旧 token 401、旧密码 5003、新密码可登录；越权 403/404；评论 rootId 继承与非法目标 400；XSS 消毒；活动名额与时间校验；分页上限；上传白名单与魔数；actuator health | 关键项均符合预期 | 同上 |
| 前端构建 | `npm run build`（Vite 7 + terser） | **exit 0，14.65s**，52 产物 | `_audit/frontend_build_final.log`、`_audit/frontend_upgrade_report.md` |
| 静态残留扫描 | grep `process.env` / `VUE_APP` / Element UI / Vue2 写法 / `javax.*` | 仅 3 处合法 `import.meta.env`；0 残留 | Lead 扫描输出 |
| 联调 | prod profile 后端(9091) + Vite(8080) + `xm_blog_e2e` 库；agent-browser 无头 Chrome | 登录成功、看板出数、页面全部渲染 | `_audit/e2e_sweep.log`、`_audit/e2e_*.png` |
| E2E 覆盖 | 管理端 10 页（首页/分类/公告/活动/博客/评论/举报/用户/管理员/个人信息；首页 `/home` 在登录验证时另测，其余 9 页在 `e2e_sweep.log`）；前台登录态 10 页（首页/博客详情/活动/活动详情/个人中心/发布/我的举报/关注/他人主页/搜索）；匿名 3 条（`/front/home` 正常、`/front/person` 与 `/front/newBlog` 跳转） | 均正常；匿名 `/front/person`、`/front/newBlog` 正确跳 `?redirect=` | 同上 |
| E2E 发现 | `Failed to resolve component: Footer`（/front/activity、/front/person） | 已修并用无头浏览器复验 `hasFooter=true`、console 无警告 | 提交内 `ActivityList.vue`；复验记录 `_audit/e2e_footer_verify.log`（`e2e_sweep.log` 为修复前版本，其中的 Footer 警告即失败证据） |

**测试账号（仅测试库种子数据）**：admin/admin（ADMIN）、zhangsan/123456、lisi/123456（USER，`manager.sql` 种子）。**上传文件落在后端工作目录下的 `files/`**（`FileController` 中 `System.getProperty("user.dir") + "/files/"`；Docker 内为 `/app/files`，compose 用命名卷 `uploads` 挂载；无 `UPLOAD_DIR` 环境变量）。

**关于「后端 80/80 用到旧种子账号」**：`manager.sql` 的种子口令为**历史 MD5 密文**（如 admin 的 `21232f297a57a5a743894a0e4a801fc3`）；`PasswordUtils` 兼容校验，登录成功后自动回写为 BCrypt（`UserService`/`AdminService` 登录路径，`updateById` 仅回写密文，不改 `token_version`；`token_version` 只在改密路径由 `updatePasswordAndIncrementTokenVersion` 递增）。

## 5. 上线前注意事项（必须看）

1. **必须配置的环境变量**（`deploy/.env.example` 有模板）：`DB_URL/DB_USERNAME/DB_PASSWORD`、`JWT_SECRET`（≥32 字节随机值）、`CORS_ALLOWED_ORIGINS`、`PUBLIC_BASE_URL`。`application-prod.yml` 的 `jwt.secret` 为空默认 `${JWT_SECRET:}`，不设即不可用；但 `application.yml` 的 `DB_USERNAME:root` / `DB_PASSWORD:123456` 默认在 prod 下仍生效，只有走 `deploy/docker-compose.yml` 时被 `${MYSQL_ROOT_PASSWORD:?}` 强制覆盖——**不要直接用 prod profile 裸启**，请注入 DB_* 或自行移除默认值。
2. **数据库**：已有旧库升级时 Flyway 会以 `baseline-on-migrate=true, baseline-version=1` 接管（以 V1 为基线、再执行 V2）。**升级前请备份库**；`manager.sql` 仍可用于全新初始化（13 表）。
3. **Docker 配置未在本机实跑**：Docker daemon 未启动，`docker compose config`/YAML 语法/nginx 静态检查通过，但需在具备 Docker 的机器上执行 `docker compose up -d --build` 首次验证。CI workflow 同理未实际触发。
4. **`.env.development` / `.env.production` 未改**：内容为旧 `VUE_APP_BASEURL=http://localhost:9091`。本机策略禁止修改 `.env.*` 文件（`secret.pattern.env-variant`）；新代码只读 `VITE_API_BASE_URL`（未定义时同源 + Vite/Nginx 代理），因此这两个文件已无作用，可自行删除或改写为 `VITE_API_BASE_URL=http://localhost:9091`。
5. **状态型安全能力**：改密后旧 token 失效依赖数据库 `user/admin.token_version`（改密递增、JWT 带版本校验），多实例天然一致；`LoginAttemptService` 的登录失败限流为进程内内存实现，多实例部署需改用共享存储（Redis）。
6. **本机遗留测试库（可删）**：`xm_blog_e2e`、`xm_blog_lead`、`xm_blog_audit2`、`xm_blog_audit2_empty`；E2E 用的后端与 Vite 进程已停止，端口 9091/8080 已释放。
7. **轻微外观问题**：管理端「管理员信息」页头像显示「加载失败」——`manager.sql` 种子 `admin.avatar` 指向 `/files/1697438073596-avatar.png`，该文件不在仓库/上传目录（本地 `files/` 仅有 E2E 上传产生的文件），属种子数据缺素材，不影响功能，未在本次修复。
8. **未做点击级 E2E** 的功能：发帖/编辑（wangEditor 富文本保存）、评论发表、活动报名、举报提交、文件上传——这些在 API 层有 80/80+69/69 覆盖，但未用无头浏览器点完；建议上线前在真浏览器手工走一遍。
9. **dist 不入库**：`vue/dist` 在 .gitignore，部署时由 `npm run build` 或 Docker 多阶段构建生成。
10. **代码仅本地提交**：分支 `upgrade/prod-hardening`，代码提交 `98e2f2e`（另有后续 docs 提交），未推送到 `origin`（https://github.com/lefan17/buzhihu_project.git）；推送需用户确认。

## 6. 回滚

- 回滚代码：`git checkout e74479e`（升级前快照）。
- 回滚数据库：升级前的备份恢复（V1/V2 均为新增对象，未删旧表；V2 详见 `V2__security_upgrade.sql`）。
- 环境：删除 `_audit/`、`_m2repo/` 即可（均已 gitignore）。

## 7. 关键文件索引

| 说明 | 路径 |
|---|---|
| 后端工程 | `buzhihu_project/springboot/` |
| 前端工程 | `buzhihu_project/vue/` |
| 部署 | `deploy/`（Dockerfile ×2、docker-compose.yml、nginx.conf、.env.example） |
| 部署手册 | `docs/DEPLOY.md` |
| CI | `.github/workflows/ci.yml` |
| 后端验证/报告 | `_audit/lead_verify.ps1`、`_audit/backend_upgrade_report.md` |
| 前端报告/构建日志 | `_audit/frontend_upgrade_report.md`、`_audit/frontend_build_final.log` |
| E2E 日志/截图 | `_audit/e2e_sweep.log`、`_audit/e2e_*.png` |
