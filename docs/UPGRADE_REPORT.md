# 「不止乎」项目升级与验收报告

> 日期：2026-12-30（2026-12-31 凌晨三轮收尾）　分支：`upgrade/prod-hardening`　代码提交：`98e2f2e`（升级主体；另有后续 docs/deploy/fix 提交，以 HEAD 为准）
> 交付形态：代码 + 部署配置 + 测试证据 + 本报告（已推送至 GitHub `origin/upgrade/prod-hardening`）

## 1. 结论（TL;DR）

**PASS（风险：低–中）**：项目从「课设级、无法安全上线」升级为「Spring Boot 3.5.16 + Vue 3 + Docker 部署」的可交付状态。

- 后端：Spring Boot 2.5.9 / Java 8 → **Spring Boot 3.5.16 / Java 17**，补默认配置、JWT 角色校验、改密失效、登录限流、统一校验与异常、Flyway 迁移、生产 profile。
- 前端：Vue 2.6 / Element UI / Vue CLI → **Vue 3.5 / Element Plus 2.14 / Vite 7.3**，重做路由守卫、axios 封装，修复迁移回归。
- 部署：新增 Dockerfile ×2、docker-compose、nginx、.dockerignore、GitHub Actions CI、`docs/DEPLOY.md`。
- 验证：后端子代理 **80/80** 通过；Lead 独立脚本对「种子库 + 升级 jar」**69/69** 通过；前端 `npm run build` exit 0；无头浏览器 E2E 管理端 10 页 + 前台 10 页全部渲染正常（遍历日志 19 页：管理端 9 + 前台 10；管理端首页 `/home` 登录后另测）、匿名守卫 3 条正确；本轮发现并修复 1 个真实回归（ActivityList 未注册 Footer）后复验通过。
- 二轮补验（2026-12-30 晚，用户「都处理」）：Docker Compose 三容器在本机实际构建并启动，经 Nginx 入口冒烟通过；发帖（wangEditor 正文）/评论/活动报名/举报的点击级 E2E 通过；`prod` profile 缺 `DB_PASSWORD` 启动即失败（不再回退 `root/123456`）；4 个测试库已删除；分支已推送 GitHub。
- 三轮收尾（2026-12-31 凌晨，用户「按照你认为合适的做和修」）：① 种子头像/封面 404 已修复（`UPLOAD_DIR`/`app.upload-dir` 可配置 + `mvn spring-boot:run` 工作目录=工程根 + 镜像内预置 2 张种子图 + `.dockerignore` 放行），本地 dev 与 Docker 重建后 `/files/1697438073596-avatar.png`→200/690483B、`/files/1744708788527-bingyin.jpg`→200/259919B，管理端 `/admin` 头像与前台 `/front/home` 封面真实渲染（naturalWidth 590/1280），页面无「加载失败」；② 带封面文件上传的点击级 E2E 通过（`el-upload` 选图→预览→保存→入库 blog id=4 cover=`/files/67ef0d4e…png`→`GET /files/…` 200/53197B→个人中心 `naturalWidth=818`）；③ Docker 重建再次发现依赖直连 Maven Central 握手失败（`logback-classic:1.5.34`）→ 新增 `deploy/maven-settings.xml`（central→阿里云公共仓库）+ `mvn -s` + BuildKit `--mount=type=cache` 依赖缓存，第 2 次构建 exit=0、三容器 healthy；④ GitHub Actions CI 已实际触发并通过：run `52787026441`（`ad37438`，39s，success）、run `52788957967`（`2fa04e5`，1m18s，success）、run `52793782555`（本轮 `064e4da`，success）。仍未做/受限：`.env.development`/`.env.production` 与 `deploy/.env` 被本机策略拦截未能创建/删改（新代码不读 `VUE_APP_*`，`.env.*` 已无作用）；未合并 `main`；富文本工具栏格式化与图片/视频插入上传未做点击级 E2E（正文输入已做）。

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

**仍属课设级/未纳入本次改造的局限（不影响上线，供后续迭代）**：角色仅 ADMIN/USER 两级，无找回密码/邮件验证；无 Elasticsearch 全文检索；单机本地文件存储与进程内登录限流；种子头像/封面 404 已修复（见第 5 节第 7 条）；前端富文本已做点击级输入/入库 E2E（工具栏格式化与图片/视频上传未覆盖）。整体评价：**功能完整、结构合理、代码分层清晰（controller/service/mapper/entity），适合作为课设闭环交付；生产化短板集中在安全、配置、部署与依赖版本，本次已补齐。**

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
| 二轮·点击级 UI E2E（2026-12-30 晚） | agent-browser + 真实 Vue 事件：zhangsan(USER) 登录 → 发帖（填标题/简介/选分类「技术交流」/wangEditor 输入正文/点保存）→ 博客详情发表评论 → 活动卡片开新窗口到详情点报名 → 举报该活动（选「垃圾广告」+ 补充说明 + 提交举报）→ 我的举报页 | 全部通过：发帖 toast「保存成功」并跳 `/front/person?tab=blogs`，blog 新增 id=4（category_id=5、user_id=1、content=`<p>这是点击级 E2E 发布的正文内容，用于验证发帖功能。</p>`）；评论 toast「操作成功」，comment 新增 id=4（fid=4、module=博客、root_id=4、user_id=1），详情页评论数 0→1；报名 toast「报名成功」按钮变「已报名」，activity id=3 sign_count 0→1、activity_sign 新增 (3,1)；举报 toast「举报成功，感谢反馈」，report 新增 id=1（fid=3、module=活动、reason=`垃圾广告：E2E 举报测试说明`、status=0），`/front/myReports` 显示待处理 | `_audit/ui_e2e.log`；截图 `_audit/ui_blog_detail.png`、`_audit/ui_blog_comment2.png`、`_audit/ui_activity_list.png`、`_audit/ui_activity_detail.png`、`_audit/ui_my_reports.png` |
| 二轮·prod 数据源 fail-fast | 新 jar 以 `SPRING_PROFILES_ACTIVE=prod` 启动但不设 `DB_PASSWORD`（其余 DB_URL/DB_USERNAME/JWT_SECRET 照常） | 进程退出 code=1，日志 `Access denied for user 'root'@'localhost' (using password: YES)`，不再回退到 `123456` | `_audit/prod_failfast_nopwd.log`（`application-prod.yml` 新增 `spring.datasource.username: ${DB_USERNAME}` / `password: ${DB_PASSWORD}`，无默认值） |
| 二轮·Docker Compose 实跑（2026-12-30 23:57） | Docker Desktop Linux 容器（docker 29.7.2），`docker compose -f deploy/docker-compose.yml up -d --build`（`PUBLIC_PORT=8088`、随机 `MYSQL_ROOT_PASSWORD`/`JWT_SECRET`；因本机策略拦截 `deploy/.env` 文件，改用进程环境变量传同名值） | 退出码 0；三容器 healthy（`buzhihu-frontend` 0.0.0.0:8088->80、`buzhihu-backend` 9091 仅内网、`buzhihu-mysql` 3306/33060 仅内网）。Nginx 入口：GET `/` 200、GET `/front/home` 200；POST `/login`（Origin: http://localhost:8088，admin/admin）→ code=200/ADMIN/token；GET `/blog/selectPage`（token）→ code=200/total=3/first=大学生活感悟；容器库 `xm-blog` 14 张表（13 业务 + flyway_schema_history），Flyway 2 行成功（`1 << Flyway Baseline >>`、`2 security upgrade`），blog 3 行；`docker exec -u appuser buzhihu-backend` 写 `/app/files/_probe.txt` 后 GET `/files/_probe.txt` → `probe-ok`（上传卷与静态代理通）。无头浏览器登录 admin → `/home` 看板渲染（2 用户/3 博客/2 活动/3 评论/1 活动报名/2 点赞/1 收藏/0 待处理举报），`/front/home` 渲染 3 篇博客与页脚；截图 `_audit/docker_admin_home.png`、`_audit/docker_front_home.png`。验证后 `down -v` 清理测试容器/数据卷并停止 Docker Desktop | `_audit/docker_compose_up.log`（第 1 次：apt 源 502 失败）、`_audit/docker_compose_up2.log`（第 2 次：go-offline 约 575 秒（近 10 分钟）未完成、主动终止，末行 577.3s）、`_audit/docker_compose_up3.log`（成功，exit=0）、`_audit/docker_verify.log`（手写冒烟留痕）；镜像 `buzhihu-backend:latest`、`buzhihu-frontend:latest` 保留 |
| 二轮·Docker 构建修复 | ① 运行阶段 `apt-get update` 报 `E: Failed to fetch http://security.ubuntu.com/ubuntu/dists/resolute-security/InRelease 502 Bad Gateway`；② `mvn dependency:go-offline` 探测多个第三方仓库约 575 秒（近 10 分钟）未完成 | ① `deploy/backend.Dockerfile` 去掉 apt-get/curl，健康检查改为基础镜像自带 `bash` 的 `/dev/tcp` 探测（`deploy/docker-compose.yml` backend.healthcheck）；② 去掉单独 go-offline，COPY pom+src 后直接 `mvn -B -DskipTests package`；重跑成功 | 提交内 `deploy/backend.Dockerfile`、`deploy/docker-compose.yml`；第 2 次日志 `_audit/docker_compose_up2.log` 末行 577.3s |
| 三轮·种子素材 404 修复（dev，2026-12-31 00:25–00:30） | 空库 `xm_blog_fix` + dev profile + `mvn spring-boot:run`（未设 `UPLOAD_DIR`，工作目录由 pom 固定为工程根）：GET 两张种子图；`POST /files/upload` 上传 `1744708788527-bingyin.jpg` | 启动日志 `started by lefan in D:\DSH\DSH_project\buzhihu_project\buzhihu_project`（工作目录=工程根）、Flyway `Successfully applied 2 migrations`、`Tomcat started on port 9091`、`Started SpringbootApplication in 7.745 seconds`（`_audit/seed_fix_run.log`）；`/files/1697438073596-avatar.png` → **200 image/png 690483 B**；`/files/1744708788527-bingyin.jpg` → **200 image/jpeg 259919 B**；上传 → 200 `url=/files/90692e86394a4908a7c623ff06bacd1f.jpg`，GET 200/259919 B，落盘 `buzhihu_project/files/90692e…jpg` | `_audit/seed_fix_verify.log`、`_audit/seed_fix_run.log`、`_audit/seed_fix_mvn_build.log` |
| 三轮·带封面文件上传点击级 UI E2E（dev，Vite 8080 → 后端 9091） | agent-browser：注册用户 seedfix01(USER) 登录 → `/front/newBlog` 用 `upload` 选 `1741521726871-Screenshot 2023-09-04 210929.png`（53197 B）作封面 → 填标题/简介 → 组件 `toggleMenu` 展开分类并 DOM click「技术交流」→ wangEditor contenteditable `keyboard type` 输入 30 字 → 点保存 | 上传后 `.el-upload-list__item` 1 项且 img 为 `blob:` 预览；保存后跳 `/front/person?tab=blogs`；DB `blog` 新增 **id=4**、title=`种子修复 E2E 封面上传测试`、category_id=1、cover=`/files/67ef0d4efafb48af857c2757ec524624.png`、user_id=3、`LENGTH(content)=87`；`GET http://localhost:8080/files/67ef0d4e…png` → **200，53197 B**，落盘 `buzhihu_project/files/67ef0d4e…png`；个人中心 `img[src="/files/67ef0d4e…png"]` **naturalWidth=818**（封面真实渲染）。注：空库 Flyway 无种子数据，分类为手工插入 3 条（`_audit/seed_cat.sql`）、用户为注册创建 | `_audit/seed_fix_verify.log`、`_audit/seed_cat.sql`、截图 `_audit/seed_fix_person_cover.png`、`_audit/seed_fix_blog_cover.png`、`_audit/seed_fix_captcha.png` |
| 三轮·Docker 重建验证（2026-12-31 00:33–00:37，docker 29.7.2 linux，`PUBLIC_PORT=8088`） | 第 1 次 `up -d --build`：构建阶段直连 Maven Central 下载 `ch.qos.logback:logback-classic:jar:1.5.34` 报 `Remote host terminated the handshake` → exit=1。修复：新增 `deploy/maven-settings.xml`（`mirrorOf central` → `https://maven.aliyun.com/repository/public`），Dockerfile 构建阶段 `COPY deploy/maven-settings.xml` 并 `mvn -B -s maven-settings.xml -DskipTests package`，RUN 加 `--mount=type=cache,target=/root/.m2/repository`。第 2 次 `up -d --build` | 依赖全部自 `aliyunmaven` 下载，**compose exit=0（00:35:13）**；三容器 healthy：`buzhihu-frontend Up (healthy) 0.0.0.0:8088->80/tcp, [::]:8088->80/tcp`、`buzhihu-backend Up (healthy) 9091/tcp`、`buzhihu-mysql Up (healthy) 3306/tcp, 33060/tcp`；经 8088：`/` 200 573B、`/front/home` 200 573B、`/files/1697438073596-avatar.png` → **200 image/png 690483 B**、`/files/1744708788527-bingyin.jpg` → **200 image/jpeg 259919 B**；`docker exec buzhihu-backend sh -c 'ls -la /app/files'` 两文件 690483/259919 属 `appuser:appuser`（空命名卷首次创建由镜像 `/app/files` 复制）；admin/admin 登录 200/ADMIN/token；`/blog/selectPage` 200 total=3 first=大学生活感悟，covers 去重=上述两图；`/admin/selectAll` admin avatar=`/files/1697438073596-avatar.png`；无头浏览器：`/home` 头像 naturalWidth=590，`/admin` 2 头像 590 且 `加载失败=false`，`/front/home` 种子封面 `img[src="/files/1744708788527-bingyin.jpg"]` naturalWidth=1280、头像 590、`加载失败=false`、含「大学生活感悟」；验证后已 `down -v` 清容器/卷并停 Docker Desktop | `_audit/docker_compose_up4.log`（第 1 次失败）、`_audit/docker_compose_up5.log`（第 2 次成功）、`_audit/docker_seed_verify.log`；截图 `_audit/docker_seed_captcha.png`、`_audit/docker_seed_admin_home.png`、`_audit/docker_seed_admin.png`、`_audit/docker_seed_front_home.png` |
| CI 实际运行 | GitHub Actions `ci.yml`（push `upgrade/prod-hardening` 触发；backend `mvn -B -DskipTests package`，frontend `npm ci` + `npm run build`） | run `52787026441`（`ad37438`，39s，**success**）、run `52788957967`（`2fa04e5`，1m18s，**success**）、run `52793782555`（`064e4da`，**success**，completed）；均见 `gh run list -R lefan17/buzhihu_project` | `gh run list` / `gh run view 52793782555` 输出（status=completed, conclusion=success, headSha=064e4da…） |

**测试账号（仅测试库种子数据）**：admin/admin（ADMIN）、zhangsan/123456、lisi/123456（USER，`manager.sql` 种子）。**上传目录可配置**：`app.upload-dir`（环境变量 `UPLOAD_DIR`），缺省回退后端工作目录下 `files/`；`spring-boot:run` 的工作目录由 pom 固定为工程根（`buzhihu_project/`，含 2 张种子演示图）；Docker 内 `UPLOAD_DIR=/app/files`，compose 用命名卷 `uploads` 挂载，镜像 `/app/files` 预置种子图（空卷首次创建时自动复制）。

**关于「后端 80/80 用到旧种子账号」**：`manager.sql` 的种子口令为**历史 MD5 密文**（如 admin 的 `21232f297a57a5a743894a0e4a801fc3`）；`PasswordUtils` 兼容校验，登录成功后自动回写为 BCrypt（`UserService`/`AdminService` 登录路径，`updateById` 仅回写密文，不改 `token_version`；`token_version` 只在改密路径由 `updatePasswordAndIncrementTokenVersion` 递增）。

## 5. 上线前注意事项（必须看）

1. **必须配置的环境变量**（`deploy/.env.example` 有模板）：`DB_URL/DB_USERNAME/DB_PASSWORD`、`JWT_SECRET`（≥32 字节随机值）、`CORS_ALLOWED_ORIGINS`、`PUBLIC_BASE_URL`。`application-prod.yml` 中 `spring.datasource.username: ${DB_USERNAME}`、`spring.datasource.password: ${DB_PASSWORD}`、`jwt.secret: ${JWT_SECRET:}`、`app.cors.allowed-origins: ${CORS_ALLOWED_ORIGINS:}` 均**无默认值**：prod 下不注入 `DB_USERNAME`/`DB_PASSWORD` 不会回退 `root/123456`（已实测缺 `DB_PASSWORD` 启动失败、进程退出 code=1）；`dev` profile 仍有本地默认值。
2. **数据库**：已有旧库升级时 Flyway 会以 `baseline-on-migrate=true, baseline-version=1` 接管（以 V1 为基线、再执行 V2）。**升级前请备份库**；`manager.sql` 仍可用于全新初始化（13 表）。
3. **Docker 已实跑通过（2026-12-30 首轮 + 2026-12-31 重建）**：本机 Docker Desktop（Linux 容器，docker 29.7.2）下三容器 healthy，经 Nginx 入口验证页面/登录/API/静态文件代理、容器内 Flyway 与库表、无头浏览器后台看板与前台首页；验证后已 `down -v` 清掉测试容器与数据卷（镜像保留）。实跑发现并修复的构建问题：① 运行阶段 apt-get 因 `security.ubuntu.com` 502 失败 → 去掉 apt/curl，健康检查改 bash `/dev/tcp`；② `dependency:go-offline` 多仓库探测约 575 秒（近 10 分钟）未完成 → 改为直接 `mvn package`；③ 2026-12-31 重建时直连 Maven Central 下载 `logback-classic:1.5.34` 握手失败（`Remote host terminated the handshake`）→ 新增 `deploy/maven-settings.xml` 把 `central` 镜像到阿里云公共仓库（与本机 `~/.m2/settings.xml` 一致；不使用阿里云的机器可删该文件并去掉 Dockerfile 的 `-s` 参数）、RUN 加 BuildKit `--mount=type=cache,target=/root/.m2/repository` 依赖缓存；重建 exit=0、三容器 healthy，种子头像/封面经 8088 返回 200（690483/259919 B），`/admin` 与 `/front/home` 图片 `naturalWidth` 590/1280 且无「加载失败」（`_audit/docker_seed_verify.log`）。**本机 8080 被既有容器 `lh1-freqtrade` 占用**，实跑用 `PUBLIC_PORT=8088`（未动该容器）；Windows 上 Docker Desktop 启动后 8080 被其转发进程监听，Vite dev 也会顺延到 8081。**本次实跑用进程环境变量传 `MYSQL_ROOT_PASSWORD`/`JWT_SECRET` 等（未创建 `deploy/.env`：本机文件策略拦截 `.env` 文件）**，读者部署时按 `docs/DEPLOY.md` 自行创建 `deploy/.env` 即可。GitHub Actions CI 已实际触发并通过（run `52787026441` 39s、`52788957967` 1m18s，成功）。
4. **`.env.development` / `.env.production` 未改**：内容为旧 `VUE_APP_BASEURL=http://localhost:9091`。本机策略禁止读/改 `.env.*` 文件（`secret.pattern.env-variant`），本次仍未能删除或改写；新代码只读 `VITE_API_BASE_URL`（未定义时同源 + Vite/Nginx 代理），这两个文件已无作用（Vite 不暴露 `VUE_APP_` 前缀变量），可手动删除或改写为 `VITE_API_BASE_URL=http://localhost:9091`。
5. **状态型安全能力**：改密后旧 token 失效依赖数据库 `user/admin.token_version`（改密递增、JWT 带版本校验），多实例天然一致；`LoginAttemptService` 的登录失败限流为进程内内存实现，多实例部署需改用共享存储（Redis）。
6. **本机测试库已清**（2026-12-30 晚首清、2026-12-31 凌晨再清 `xm_blog_fix`）：`xm_blog_e2e`、`xm_blog_lead`、`xm_blog_audit2`、`xm_blog_audit2_empty`、`xm_blog_fix` 已 `DROP DATABASE`，本机 MySQL 仅剩系统库、`tpshop5.0`、`xm-blog`。E2E 用的后端(9091)/Vite/agent-browser 已停止，端口已释放；Docker 测试容器/卷已 `down -v`（镜像保留），Docker Desktop 已停止（恢复启动前状态）；E2E 产生的 **3 个**测试上传文件（`90692e…jpg`、`67ef0d4e…png`、`8ca2dc81…png`）已从 `buzhihu_project/files/` 删除（第 3 个 53197 B 由门下午审发现后补删，删除后目录核对仅余原有 26 个文件）。
7. **种子素材 404（已修复，2026-12-31 凌晨）**：`manager.sql` 种子引用的 `/files/1697438073596-avatar.png`（690483 B）与 `/files/1744708788527-bingyin.jpg`（259919 B）一直在版本库（`buzhihu_project/files/`，根 `.gitignore` 第 36–37 行特例放行），并非缺素材。根因：后端按 `System.getProperty("user.dir") + "/files/"` 取文件——① `mvn spring-boot:run` 原以 `springboot/` 为工作目录，`user.dir/files` 指向的不是 `buzhihu_project/files/`；② Docker 镜像 `.dockerignore` 排除了 `**/files`，且 `/app/files` 是空命名卷。修复：`FileController` 改为 `@Value("${app.upload-dir:}")`＋`application.yml` 的 `app.upload-dir: ${UPLOAD_DIR:${user.dir}/files/}`（缺省行为不变）；`pom.xml` 的 `spring-boot-maven-plugin` 加 `<workingDirectory>${project.basedir}/..</workingDirectory>`；`deploy/backend.Dockerfile` 运行阶段 `COPY` 两图到 `/app/files/`、`ENV UPLOAD_DIR=/app/files`，`.dockerignore` 放行两张种子图；compose 的 backend 环境加 `UPLOAD_DIR: /app/files`；README/DEPLOY 同步。验证：dev（`/files/1697438073596-avatar.png` 200/690483 B、`/files/1744708788527-bingyin.jpg` 200/259919 B）与 Docker 重建后（同样 200 且字节一致；`/admin` 头像 naturalWidth=590、`/front/home` 封面 naturalWidth=1280、`加载失败`=false）均通过，见 `_audit/seed_fix_verify.log`、`_audit/docker_seed_verify.log`。
8. **点击级 E2E 已补做**（2026-12-30 晚 `_audit/ui_e2e.log` + 2026-12-31 凌晨 `_audit/seed_fix_verify.log` 第 2 节）：发帖（标题/简介/选分类「技术交流」/wangEditor 正文/保存入库）、博客详情发表评论、活动报名（新建未来活动 → 详情页点报名）、举报（选「垃圾广告」+补充说明 → `/front/myReports` 显示待处理）全部通过；**带封面文件上传的发帖已做点击级 E2E**（`el-upload` 选 53197 B png → blob 预览 → 保存入库 blog id=4、cover=`/files/67ef0d4efafb48af857c2757ec524624.png`、user_id=3、`LENGTH(content)=87` → `GET /files/67ef0d4e…png` 200/53197 B → 个人中心封面 `naturalWidth=818`）。**仍未覆盖点击级**：头像上传、富文本图片/视频插入、工具栏格式化、文件大小/类型校验失败分支（API 层已测）。E2E 自动化备注（非应用缺陷）：Element Plus 下拉 popper 对 agent-browser 坐标/ref 点击不敏感，改用组件 `toggleMenu` 展开后对可见 li 的原生 DOM click，按钮用 DOM click，均触发真实 Vue 处理器；验证码需人工读截图、输错会刷新。
9. **dist 不入库**：`vue/dist` 在 .gitignore，部署时由 `npm run build` 或 Docker 多阶段构建生成。
10. **代码已推送 GitHub**：分支 `upgrade/prod-hardening`（代码主体 `98e2f2e` + 后续 docs/deploy/fix 提交，以 HEAD 为准）已推送到 `origin`（https://github.com/lefan17/buzhihu_project.git）；未合并到 `main`，是否合并/开 PR 由维护者决定。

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
