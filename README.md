# 不止乎 · buzhihu

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-17-007396.svg)](buzhihu_project/springboot)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.16-6DB33F.svg)](buzhihu_project/springboot)
[![Vue](https://img.shields.io/badge/Vue-3.5-4FC08D.svg)](buzhihu_project/vue)
[![Vite](https://img.shields.io/badge/Vite-7-646CFF.svg)](buzhihu_project/vue)
[![MySQL](https://img.shields.io/badge/MySQL-8.4%20LTS-4479A1.svg)](manager.sql)
[![CI](https://github.com/lefan17/buzhihu_project/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/lefan17/buzhihu_project/actions/workflows/ci.yml)

> 不止乎——一个面向校园的内容社区：写博客、看活动、交朋友。
> 「知道的越多，越觉得不止于此。」

基于 **Spring Boot 3.5 + Vue 3** 前后端分离实现的轻量内容社区，覆盖 **内容创作（博客）→ 互动（点赞/收藏/评论/关注）→ 运营（活动/报名/公告）→ 治理（举报/封禁）** 的完整闭环，并配有数据看板的后台管理系统。提供 Docker Compose 一键部署与 GitHub Actions CI。

## ✨ 功能特性

**前台（游客可读，登录后参与）**

- 📝 博客：分类浏览、富文本发布、标签、**关键词搜索（标题/正文 LIKE 模糊匹配）**、阅读量
- 🎯 活动中心：活动列表/详情、在线报名、**名额上限**、报名状态
- ❤️ 互动：点赞、收藏、评论（树形回复）
- 👥 关注流：关注作者、首页聚合关注动态
- 🔔 站内通知：评论/回复、点赞、收藏、报名、系统等消息，未读角标（**@ 提及通知未实现**，见「已知限制」）
- 🧑 个人中心：我的博客 / 报名 / 点赞 / 收藏 / 评论；公开个人主页（`/front/user`）
- 🏠 公告栏、站内搜索

**后台（管理员）**

- 用户管理（含封禁/解封）、博客/评论/分类管理、活动管理（含名额设置）
- **举报处理**：忽略 / 删除内容 / 封禁账号，处理结果自动通知内容作者
- **数据看板**：总量统计、7 日趋势、分类分布、互动榜单（报名最多的活动 / 点赞最多的文章）

**安全设计**

- JWT 无状态鉴权（角色 ADMIN/USER），**只从请求 Header 读取 token**（不再接受查询串 token）；角色 ADMIN/USER
- 密码 **BCrypt** 加盐存储（兼容历史 MD5 密文并在登录成功后自动升级）；改密后 `token_version` 递增，**旧 token 立即失效**
- 写操作归属校验（普通用户只能改自己的内容），管理接口严格鉴权；前台只读接口公开放行
- DTO 表单校验（`jakarta.validation`：注册用户名/密码规则、博客标题/内容、活动日期/名额、评论内容等），统一异常返回
- 富文本入库前 **jsoup 消毒**，评论内容清洗并限长，防存储型 XSS
- 图片上传：**扩展名白名单**（jpg / jpeg / png / gif / webp / bmp；并校验文件头魔数）+ 单文件 **20MB** 上限
- 分页上限 **50**（防止超大 pageSize 拖垮数据库）；登录失败限流（进程内计数）
- CORS 白名单（`app.cors.allowed-origins`）：dev（`application.yml`）默认 `*`，prod（`application-prod.yml`）默认空并由 `CORS_ALLOWED_ORIGINS` 注入；`prod` profile 关闭 SQL 打印、不提供默认数据库密码与 JWT 密钥

## 🧱 技术栈

| 端 | 技术 |
|---|---|
| 后端 | Spring Boot 3.5.16 · Java 17 · MyBatis 3（mybatis-spring-boot-starter 3.0.5）· PageHelper 2.1.1 · Flyway · Spring Validation · Actuator（仅 health）· JWT (java-jwt 4.6.2) · Hutool · jsoup 1.24.1 · MySQL 8.4 |
| 前端 | Vue 3.5 · Vue Router 4 · Element Plus 2.x · Vite 7 · Axios · wangEditor · highlight.js |
| 环境 | JDK 17 · Maven 3.9+ · MySQL 8.4（LTS，8.x 均可）· Node 20+ |
| 部署 | Docker 多阶段构建 · Nginx 1.27 · Docker Compose（MySQL 8.4 + 后端 + 前端）· GitHub Actions CI |

## 📁 目录结构

```
buzhihu_project/                # 仓库根（Git 根）
├── buzhihu_project/            # 工程代码（两层目录，注意）
│   ├── springboot/             # 后端（Spring Boot 3.5.16 / Java 17，端口 9091）
│   │   ├── pom.xml
│   │   └── src/main/
│   │       ├── java/com/example/
│   │       │   ├── controller/ # 16 个模块的 REST 接口
│   │       │   ├── service/    # 业务逻辑（含归属校验、XSS 消毒、通知）
│   │       │   ├── mapper/     # MyBatis（XML + 注解）
│   │       │   ├── dto/        # 请求 DTO 校验（注册 / 博客 / 评论 / 活动等）
│   │       │   └── common/     # JWT 拦截器、CORS、统一返回、异常处理
│   │       └── resources/
│   │           ├── application.yml       # 公共配置（dev 本地默认值）
│   │           ├── application-prod.yml  # 生产 profile（无默认数据库账号口令/密钥，关闭 SQL 打印；未覆盖 DB_URL）
│   │           ├── mapper/               # MyBatis XML
│   │           └── db/migration/         # Flyway 迁移脚本（V1 基线建表 / V2 安全升级 / V3 审计加固索引 / V4 P2 加固 / V5 删除冗余索引）
│   └── vue/                    # 前端（Vue 3 + Vite，端口 8080）
│       ├── vite.config.js      # 开发代理（/login、/register、API 前缀 → localhost:9091）
│       └── src/
│           ├── router/         # Vue Router 4（history 模式）
│           ├── utils/request.js # axios 封装（baseURL 取 VITE_API_BASE_URL，默认同源相对路径）
│           ├── views/
│           │   ├── front/      # 前台页面（Home/Activity/BlogDetail/Person/...）
│           │   └── manager/    # 后台页面（User/Blog/Report/Dashboard/...）
├── deploy/                     # 部署物
│   ├── backend.Dockerfile      # 后端多阶段镜像（maven:3.9-eclipse-temurin-17 → eclipse-temurin:17-jre）
│   ├── frontend.Dockerfile     # 前端多阶段镜像（node:20-alpine 构建 → nginx:1.27-alpine）
│   ├── nginx.conf              # SPA history 路由 + 后端 API 分流反代
│   ├── docker-compose.yml      # mysql + backend + frontend 一键部署（生产不导入种子数据）
│   ├── docker-compose.dev.yml  # 本地演示覆盖文件：挂回 manager.sql 种子脚本（禁止用于生产）
│   └── .env.example            # 部署环境变量模板（复制为 deploy/.env 后修改）
├── docs/
│   └── DEPLOY.md               # 部署与运维详版手册（HTTPS / 备份 / 升级 / 排障）
├── .github/workflows/ci.yml    # GitHub Actions CI（后端测试+打包 + 前端构建）
├── .dockerignore               # Docker 构建上下文忽略清单（仓库根）
├── manager.sql                 # 数据库脚本（V1–V3 结构全量快照（13 张表 + 种子数据，不含 V4/V5 新增结构），不含 CREATE DATABASE）
└── 项目体检报告.md              # 架构体检与修复记录
```

**数据模型（13 表）**：`user` `admin` `category` `blog` `activity` `activity_sign` `comment` `likes` `collect` `follow` `notice` `notification` `report`

## 🚀 快速开始

**环境要求**：JDK 17 · Maven 3.9+ · MySQL 8.x（推荐 8.4 LTS）· Node 20+ · npm

**1. 初始化数据库**

> ⚠️ `manager.sql` 是 **V1–V3 结构**的 13 张表 DDL + 种子数据（**不含** V4 新增的 `report.pending_key`/`notice.content` TEXT/索引与 V5 的删索引），**不包含 `CREATE DATABASE`**，必须先手工建库再导入（旧文档里「一条命令建库」的说法已修正）。

```bash
# ① 先建库（utf8mb4）
mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS \`xm-blog\` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"

# ② 再导入表结构与种子数据
mysql -uroot -p xm-blog < manager.sql
```

> - 后端默认连接 `localhost:3306/xm-blog`，账号 `root/123456`（`application.yml` 的 dev 默认值），可用环境变量 `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` 覆盖。
> - **表结构升级由 Flyway 在后端启动时自动完成**：空库按 `V1 → V2 → V3 → V4 → V5` 依次建表与升级；已有旧库（旧版 `manager.sql` 导入、结构停在 V1）由 `baseline-on-migrate` 把 V1 记为基线，再执行 V2 安全升级、V3 审计加固索引、V4 P2 加固与 V5 删除冗余索引。**不要重导旧脚本，也不要用重导 `manager.sql` 当升级手段**（会 DROP 表丢数据，且与 `flyway_schema_history` 不一致）。
> - **`manager.sql` 是 V1+V2+V3 的全量快照**（13 张表 + V1–V3 索引 + 种子数据），**不含 V4/V5 的结构变化**；仅用于新建本地库：手工导入后首次启动后端需设 `SPRING_FLYWAY_BASELINE_VERSION=3`（让 Flyway 把已导入的结构记为 V3 基线，避免重放 V2 报 `Duplicate column name 'token_version'`），随后 Flyway 自动执行 V4（report 待处理唯一键、notice.content 扩 TEXT、新索引）与 V5（删冗余索引）。空库直接交给 Flyway 建表则不需要该变量（但 V1 不含种子数据）。
> - `manager.sql` 里的种子数据（`admin`、`zhangsan`、`lisi` 等）仅用于本地演示/课设，**生产必须改密**（见下文「种子账号」）；生产 Compose 不挂载 `manager.sql`，不会自动导入种子数据；生产首次管理员用 `ADMIN_BOOTSTRAP_USERNAME` / `ADMIN_BOOTSTRAP_PASSWORD` 引导创建（见「部署」）。

**2. 启动后端**（端口 9091）

```bash
cd buzhihu_project/springboot
mvn spring-boot:run
```

> - 需要 JDK 17（`java -version`、`JAVA_HOME` 指向 17）与 Maven 3.9+。也可以先 `mvn -B verify`（运行 35 个测试类 / 364 项测试并打包；仅打包可加 `-DskipTests`），再从工程根（`buzhihu_project/`，含 `files/` 的那层）启动：`java -jar springboot/target/*.jar`（最终 jar 名以 `pom.xml` 的 `finalName` 为准，故用通配）。
> - **上传/读取目录**：默认是「后端工作目录/files」，可用 `UPLOAD_DIR`（对应 `app.upload-dir`）覆盖。`mvn spring-boot:run` 已由 `pom.xml` 的 `spring-boot-maven-plugin` 固定以工程根为工作目录，因此 `manager.sql` 种子引用的 `/files/1697438073596-avatar.png`、`/files/1744708788527-bingyin.jpg`（在 `buzhihu_project/files/`）可直接访问，新上传的图片也落在该目录；若从其它目录直接 `java -jar` 启动，请把 `UPLOAD_DIR` 指向 `buzhihu_project/files` 或先切到工程根。

**3. 启动前端**（端口 8080，浏览器访问 <http://localhost:8080>）

```bash
cd buzhihu_project/vue
npm install
npm run dev
```

> - 需要 Node 20+。`npm run dev` 为 Vite 开发服务器（8080），开发代理把 API 前缀转发到 `http://localhost:9091`，前端无需单独配置后端地址；如后端不在本机 9091，可用 `VITE_API_BASE_URL` 覆盖（默认留空 = 同源相对路径）。
> - `npm run serve` 保留为 `npm run dev` 的等价别名（兼容旧命令/旧文档）；`npm run build` 产出 `dist/`，`npm run preview` 本地预览构建产物。
> - 生产构建走同源相对路径，由 Nginx 在同域把 `/blog/`、`/user/` 等 API 前缀反代到后端（见 `deploy/nginx.conf`）。

**默认地址**：前端 <http://localhost:8080> · 后端 <http://localhost:9091>

**种子账号（仅课设演示）**

| 角色 | 账号 | 密码 |
|---|---|---|
| 管理员 | `admin` | `admin` |
| 普通用户 | `zhangsan` / `lisi` | `123456` |

> ⚠️ 以上为 `manager.sql` 内置的演示账号（MD5 密文，首次登录成功后自动升级为 BCrypt）。**生产环境上线前必须修改密码**，或不要导入种子数据、用 `ADMIN_BOOTSTRAP_USERNAME` / `ADMIN_BOOTSTRAP_PASSWORD` 在空库首次启动时引导创建管理员（见「部署」）；`admin/admin` 不可对外暴露。生产 Compose 不挂载 `manager.sql`、不会自动导入这些账号；只有本地演示叠加 `docker-compose.dev.yml` 时才会导入。

## 🔧 环境变量

后端配置支持环境变量注入（`application.yml` 的 dev 默认值仅用于本地；`application-prod.yml` 无默认数据库账号口令与 JWT 密钥，缺失或 JWT 密钥不合规会**拒绝启动**。注意 `DB_URL` 不在 `application-prod.yml` 覆盖范围内：非 Compose 部署必须显式配置，否则会回退本地默认地址；Compose 已在环境里给出容器内默认串，外部数据库可用 `.env` 的 `DB_URL` 覆盖）。

| 变量 | 说明 | dev 默认值 | prod 要求 |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | 激活的 profile（`dev` / `prod`） | `dev` | `prod` |
| `DB_URL` | JDBC 连接串 | `jdbc:mysql://localhost:3306/xm-blog?useUnicode=true&characterEncoding=utf-8&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai`（仅本地 dev，已移除 `allowMultiQueries`） | 非 Compose 部署**必须显式配置**（`application-prod.yml` 未覆盖 `spring.datasource.url`，不设会回退 `localhost:3306`）；Compose 默认 `${DB_URL:-容器 mysql 串（sslMode=REQUIRED）}`，对接外部数据库时在 `.env` 覆盖 `DB_URL`；生产必须启用 TLS（推荐 `sslMode=VERIFY_CA&trustCertificateKeyStoreUrl=...` 并提供 truststore，或 `sslMode=REQUIRED`），**不要**开启 `allowMultiQueries=true` |
| `DB_USERNAME` | 数据库账号 | `root` | **必填**（无默认值，缺失拒绝启动） |
| `DB_PASSWORD` | 数据库密码 | `123456` | **必填**（无默认值，缺失拒绝启动）；Docker Compose 下由必填的 `MYSQL_ROOT_PASSWORD` 注入 |
| `JWT_SECRET` | JWT 签名密钥 | dev 内置开发用默认串 | **必填**，≥ 32 字节随机串（`openssl rand -base64 48`），缺失、过短或命中弱口令/历史默认特征拒绝启动 |
| `CORS_ALLOWED_ORIGINS` | 允许跨域的前端来源（逗号分隔） | `*` | 默认空（`application-prod.yml` 为 `${CORS_ALLOWED_ORIGINS:}`），必须显式填写实际对外地址（如 `https://your-domain.example`）；为空时不放行任何跨域来源（同域反代部署可不跨域） |
| `TRUSTED_PROXIES` | 可信代理 IP 列表（逗号分隔，支持 IPv4 CIDR；IPv6 仅精确匹配，对应 `trusted-proxies`） | 空（不信任任何转发头）；Compose 默认 `172.31.0.0/24` | 非 Compose 部署在 nginx 等反向代理之后时必须设为代理的出口 IP/网段，否则后端看到的 `remoteAddr` 都是代理地址，所有请求共享同一个登录限流键；**不要**填 `0.0.0.0/0`；Compose 子网由 `COMPOSE_SUBNET` 决定 |
| `ADMIN_BOOTSTRAP_USERNAME` | 首次管理员引导：要创建的管理员用户名 | 空（不引导） | 仅当 `admin` 表为空时生效；与下一个变量**必须同时设置**（只配一个启动时报 "首次管理员引导配置不完整"）；已有管理员时忽略；用户名满足 3–20 位字母/数字/下划线 |
| `ADMIN_BOOTSTRAP_PASSWORD` | 首次管理员引导：初始密码 | 空（不引导） | 仅 `admin` 表为空时生效；须满足密码强度（8–32 位且同时含字母和数字），由 `AdminService.add` 以 BCrypt 存储；**创建成功后请从 .env/环境变量移除**（未配密码时不会把明文写入日志） |
| `PUBLIC_BASE_URL` | 文件/资源对外访问基址（可选） | 空 | 留空返回相对路径 `/files/xxx`（同域反代部署推荐留空）；独立域名/对象存储时填写 |
| `UPLOAD_DIR` | 后端上传/读取目录（`app.upload-dir`） | 工作目录下的 `files/` | 镜像内固定 `/app/files`（compose 挂命名卷 `buzhihu_uploads`，空卷首次创建会复制镜像里预置的种子演示图） |
| `PUBLIC_PORT` | 仅 Docker Compose：前端宿主机端口 → 容器 80 | — | 默认 `8080` |
| `JAVA_OPTS` | 仅 Docker Compose：后端 JVM 参数 | — | 默认 `-Xms256m -Xmx512m` |
| `COMPOSE_SUBNET` | 仅 Docker Compose：`buzhihu_net` 自定义桥接子网 | — | 默认 `172.31.0.0/24`；改动后需同步把 `TRUSTED_PROXIES` 调整为同一网段 |

> Docker Compose 部署时，上述变量写入 `deploy/.env`（由 `deploy/.env.example` 复制而来），Compose 通过 `--env-file deploy/.env` 读取。
> Compose 中 backend 的 `DB_PASSWORD` 直接取必填的 `MYSQL_ROOT_PASSWORD`（`DB_USERNAME` 默认 `root`），因此不再单独要求 `DB_PASSWORD`；`MYSQL_ROOT_PASSWORD`、`JWT_SECRET` 未设置时 compose 直接报错退出。

## 🐳 部署（Docker Compose 一键）

**前置**：Docker Engine 24+ 与 Docker Compose v2；构建上下文是仓库根（`deploy/docker-compose.yml` 中 `context: ..`）。

```bash
# 1. 准备环境变量（在仓库根执行）
cp deploy/.env.example deploy/.env

# 2. 编辑 deploy/.env：必须设置 MYSQL_ROOT_PASSWORD、JWT_SECRET（≥32 字节随机串），并设置 CORS_ALLOWED_ORIGINS
#    （生产把 CORS_ALLOWED_ORIGINS 改成前端对外地址，如 https://your-domain.example；必填项未设置时 compose 直接报错）

# 3. 构建并后台启动（首次构建镜像；MySQL 初始化空库，表结构由后端 Flyway V1→V5 创建，不导入种子数据）
docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build

# 4. 查看状态 / 日志
docker compose -f deploy/docker-compose.yml --env-file deploy/.env ps
docker compose -f deploy/docker-compose.yml --env-file deploy/.env logs -f backend

# 5. 访问 http://<宿主机IP>:<PUBLIC_PORT>（默认 8080）

# 本地演示（仅限本地：叠加 dev 覆盖文件，MySQL 空卷首次初始化时导入 manager.sql 种子数据）
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.dev.yml --env-file deploy/.env up -d --build
```

**服务说明**

| 服务 | 镜像 / 构建 | 容器端口 | 说明 |
|---|---|---|---|
| `mysql` | `mysql:8.4` | 3306（不发布到宿主机） | 首次初始化时由 `MYSQL_DATABASE=xm-blog` 建空库；生产 compose 不挂载 `manager.sql`，表结构由后端 Flyway V1→V5 创建/升级，不导入种子数据；仅叠加 `docker-compose.dev.yml` 时才会在空卷首次初始化导入 `manager.sql`（V1–V3 快照：13 表 + 种子数据，随后 Flyway 以 V3 为基线自动执行 V4、V5）；数据卷 `buzhihu_mysql_data` |
| `backend` | `deploy/backend.Dockerfile` | 9091（不发布到宿主机） | `SPRING_PROFILES_ACTIVE=prod`，等待 MySQL 健康后启动；Flyway 自动迁移（V1→V5）；compose 默认 `TRUSTED_PROXIES=172.31.0.0/24`（容器子网，可被 `.env` 覆盖）；可选 `ADMIN_BOOTSTRAP_USERNAME`/`ADMIN_BOOTSTRAP_PASSWORD` 引导首个管理员；上传目录卷 `buzhihu_uploads` → `/app/files`；健康检查 `GET /actuator/health` |
| `frontend` | `deploy/frontend.Dockerfile` | 80 → 宿主机 `${PUBLIC_PORT}` | Nginx 托管 `vue/dist`（history 路由），并把后端 API 前缀反代到 `backend:9091`；等待 backend 健康后启动 |

> - **只做配置校验（无需启动 Docker 守护进程）**：`docker compose -f deploy/docker-compose.yml --env-file deploy/.env.example config`
> - **必填校验**：未设置 `MYSQL_ROOT_PASSWORD` 或 `JWT_SECRET` 时，compose 直接报错（`MYSQL_ROOT_PASSWORD is required` / `JWT_SECRET is required (>=32 bytes)`）。
> - **生产不自动导入种子数据**：`docker-compose.yml` 不再挂载 `manager.sql`，空库只由 Flyway 执行 V1→V5，因此没有 `admin/admin`、`zhangsan/123456` 等演示账号；**首次部署**在 `deploy/.env` 设置 `ADMIN_BOOTSTRAP_USERNAME` 与 `ADMIN_BOOTSTRAP_PASSWORD`（同时设置，密码 8–32 位且同时含字母和数字），后端启动时若 `admin` 表为空会自动创建一个管理员（BCrypt 存储）；创建成功后请把这两个变量从 `.env` 移除并重建 backend（表非空时它们会被忽略）；不要用 `manager.sql` 的默认账号上线。**本地演示**用 `-f deploy/docker-compose.yml -f deploy/docker-compose.dev.yml up -d --build` 挂回种子脚本（dev 覆盖文件同时设置 `SPRING_FLYWAY_BASELINE_VERSION=3`，因为 `manager.sql` 是 V1–V3 快照，Flyway 随后自动执行 V4、V5）。
> - **数据卷说明**：`docker-compose.dev.yml` 的 `manager.sql` 初始化只在 `mysql_data` 为空时执行；已有数据卷重跑 `up` 不会重复导入。想重新初始化可 `docker compose ... down -v`（会删除数据库与上传文件，慎用）。
> - **可信代理（`TRUSTED_PROXIES`）**：Compose 中 backend 位于 frontend Nginx 之后，`buzhihu` 网络固定在自定义子网（`COMPOSE_SUBNET`，默认 `172.31.0.0/24`），compose 默认把 `TRUSTED_PROXIES` 设为该网段，因此后端能按真实客户端 IP 记录和限流；支持逗号分隔的精确 IP 或 IPv4 CIDR（IPv6 仅精确），**不要填 `0.0.0.0/0`**。非 Compose 部署默认 `TRUSTED_PROXIES` 为空 = 不信任转发头；此时后端只能看到代理地址，所有请求共享同一登录限流键。`nginx.conf` 已透传 `X-Real-IP` 与 `X-Forwarded-For`。
> - **数据库连接加固（JDBC）**：`deploy/docker-compose.yml` 的 `DB_URL` 已移除 `allowMultiQueries`（后端 SQL 均为单语句），默认 `sslMode=REQUIRED`（MySQL 8.4 镜像自签证书，加密容器内网链路但不校验证书）；对接托管/外部 MySQL 时在 `DB_URL` 中改为 `sslMode=VERIFY_CA&trustCertificateKeyStoreUrl=...`（挂载 truststore，按需 `trustCertificateKeyStorePassword`），任何环境都不要重新开启 `allowMultiQueries`。本地 `application.yml` 默认串仅保留 `useSSL=false` 供免证书的本地开发使用。
> - **容器加固**：三服务均设 `security_opt: ["no-new-privileges:true"]` 与 `mem_limit`/`pids_limit`（mysql 1g/512、backend 1g/256、frontend 128m/128，保守经验值未压测）；`backend` 以非 root `appuser` 运行并 `cap_drop: ["ALL"]`；`frontend`（Nginx 绑定 80，master root 启动后降权）`cap_drop: ["ALL"]` 仅加回 `CHOWN`/`SETGID`/`SETUID`/`NET_BIND_SERVICE`；`mysql` 保留官方入口脚本所需权限、不做 `cap_drop`；未启用 `read_only`（Nginx 入口脚本与缓存/pid 仍需可写路径）。
> - **单镜像构建**（可选，在仓库根执行）：
>   `docker build -f deploy/backend.Dockerfile -t buzhihu-backend:latest .`
>   `docker build -f deploy/frontend.Dockerfile -t buzhihu-frontend:latest .`
> - 更详细的部署、HTTPS、备份与排障见 [`docs/DEPLOY.md`](./docs/DEPLOY.md)。

**HTTPS（生产必须）**

Compose 只对外暴露 HTTP 端口（`PUBLIC_PORT`），HTTPS 建议二选一，两种都不需要改前端代码：

1. **云 SLB / 负载均衡终止 TLS（推荐）**：在 SLB 上配置 443 监听与证书，后端回源到 `<宿主机IP>:<PUBLIC_PORT>`（HTTP）。回源时 SLB 应透传 `Host`、`X-Forwarded-Proto: https`、`X-Forwarded-For`。此时把 `CORS_ALLOWED_ORIGINS` 设为 `https://your-domain.example`。
2. **宿主机 Nginx / Caddy 终止 TLS**：宿主 443 监听并挂载证书，反代到 `http://127.0.0.1:<PUBLIC_PORT>`（与 compose 容器同一路径）。证书续期可用 certbot / acme.sh；宿主 Nginx 配置里同样传递 `X-Forwarded-Proto https` 与 `X-Forwarded-For`。

> 无论哪种方式，浏览器只访问 `https://your-domain.example`；如启用 HTTPS 后出现混合内容告警，检查 `PUBLIC_BASE_URL` 与前端资源地址是否被写死为 `http://`。

**备份与恢复**

```bash
# 数据库备份（--single-transaction 保证一致性；密码取自容器内环境变量，不出现在命令行）
mkdir -p backup
docker exec buzhihu-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysqldump -uroot --single-transaction --routines --triggers --databases "xm-blog"' > backup/xm-blog-$(date +%F).sql

# 数据库恢复
docker exec -i buzhihu-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot' < backup/xm-blog-2026-12-30.sql

# 上传目录（命名卷 buzhihu_uploads → 容器内 /app/files）备份 / 恢复
docker run --rm -v buzhihu_uploads:/data -v "$PWD/backup":/backup alpine tar czf /backup/uploads-$(date +%F).tar.gz -C /data .
docker run --rm -v buzhihu_uploads:/data -v "$PWD/backup":/backup alpine tar xzf /backup/uploads-2026-12-30.tar.gz -C /data
```

> 备份文件请异地/异盘保存并保留 7–30 天，至少做一次恢复演练；上传文件与数据库需在同一时间点配套备份。

**升级与迁移**

- **表结构升级**：由 Flyway 在后端启动时自动执行 `buzhihu_project/springboot/src/main/resources/db/migration/` 下尚未应用的脚本（`V1` 基线建表、`V2` 安全升级、`V3` 审计加固索引、`V4` P2 加固（`report` 待处理举报唯一键、`notice.content` 扩 TEXT、4 个索引）、`V5` 删除冗余索引（`activity_sign.idx_activity_sign_activity`））。升级前先做数据库备份；不要手工改表后指望 Flyway 自动对齐。
- **`manager.sql` 与 Flyway 的关系**：Flyway 是唯一的结构升级通道；`manager.sql` 只是新建本地库/演示用的 V1+V2+V3 全量快照（不含 V4/V5 变化）。**已有库升级不要重导 `manager.sql`（包括旧脚本）**——它会 DROP 并重建 13 张业务表，既丢数据又与 `flyway_schema_history` 不一致；旧库直接启动新版本，由 Flyway 执行尚未应用的最新迁移（如 V4、V5）。新库二选一：① 空库直接启动，让 Flyway 跑 V1→V5（无种子数据）；② 手工导入 `manager.sql`，首次启动设 `SPRING_FLYWAY_BASELINE_VERSION=3`（或使用 `docker-compose.dev.yml`），随后 Flyway 自动执行 V4、V5。
- **从旧库迁移到新版本**：V2 安全升级脚本（`V2__security_upgrade.sql`）会给 `user.username`、`category.name` 增加唯一索引并新增若干普通索引，V3 审计加固脚本（`V3__audit_hardening.sql`）会给 `admin.username` 增加唯一索引并补 5 个普通索引，V4（`V4__p2_hardening.sql`）会给 `report` 加待处理举报唯一键（`pending_key` + `uk_report_pending`）——**若旧库存在重复用户名（user / admin）、重复分类名或同一用户对同一内容（module+fid）的多条待处理（status=0）举报，需先清理重复再启动升级**，否则迁移会失败并中止启动。先备份，再排查：
  ```sql
  SELECT username, COUNT(*) c FROM `user` GROUP BY username HAVING c > 1;
  SELECT username, COUNT(*) c FROM `admin` GROUP BY username HAVING c > 1;
  SELECT name, COUNT(*) c FROM `category` GROUP BY name HAVING c > 1;
  ```
  重复的待处理举报（V4 预检会在启动时给出重复组数并中止迁移）用仓库里的只读预检脚本排查：`deploy/preflight/v4_report_duplicates.sql`，按其末尾人工清理步骤处理后再启动。
- **种子数据**：生产环境不导入 `manager.sql` 的演示数据——`docker-compose.yml` 已不再挂载它，生产空库不会生成 `admin/admin`、`zhangsan/123456`、`lisi/123456`；仅本地演示叠加 `docker-compose.dev.yml` 时会导入，且上线前必须改密/删除。生产首个管理员请用 `ADMIN_BOOTSTRAP_USERNAME` / `ADMIN_BOOTSTRAP_PASSWORD` 引导创建（见「部署」）。
- **代码升级**：`git pull` 后重新 `docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build`；运行数据在命名卷中，重建容器不丢数据。

## 🛡️ 安全说明

- **鉴权**：JWT 仅从请求 Header（`token`）读取，查询串里的 token 一律忽略；改密后旧 token 立即失效；管理接口需 `ADMIN` 角色，写操作做归属校验。**活动管理为管理员专属**：`POST/PUT/DELETE /activity/*` 写接口仅 `ADMIN` 可访问（`JwtInterceptor` 统一拦截，`ActivityService` 的 `requireAdmin()` 兜底，普通用户实测调用一律 403）；普通用户只读浏览活动与报名/取消报名。
- **内容作者归属**：管理端新建/编辑博客与活动**必须选择一名普通用户作为作者**（新建时 `userId` 必填；编辑时若传 `userId` 也须为存在、角色为 `USER` 且未被封禁的用户，不传则保持原归属）；普通用户**不能**新建/编辑/删除活动（管理员专属）；发布博客时作者强制为本人（忽略请求里的 `userId`），普通用户编辑自己的博客不能转移归属。管理端的「发布人」下拉来自 `/user/selectAll`（仅管理员可访问）。
- **密码**：新密码 BCrypt 加盐存储；历史 MD5 密文在登录成功后自动升级为 BCrypt；注册要求用户名 3–20 位字母/数字/下划线，密码 8–32 位且同时含字母和数字。
- **输入校验与 XSS**：注册/博客/评论/活动等使用 DTO 校验；博客正文与评论入库前经 jsoup 白名单消毒（评论限长 1000 字符）。
- **上传**：仅允许图片扩展名 `jpg/jpeg/png/gif/webp/bmp`，并校验文件头魔数；单文件 ≤ 20MB；Nginx `client_max_body_size 21m` 与后端 20MB 对齐；上传目录挂持久卷，生产建议再加对象存储/内容安全。
- **分页与限流**：分页 `pageSize` 上限 50；登录失败限流（进程内内存计数，重启清零、多实例不共享）；Nginx 对 `POST /login`、`POST /register` 另做按客户端 IP 限流（10r/s、`burst=20 nodelay`，超限 429，GET 页面与静态资源不受影响）。
- **跨域**：`app.cors.allowed-origins`（环境变量 `CORS_ALLOWED_ORIGINS`，逗号分隔）——dev 的 `application.yml` 默认 `*`；prod 的 `application-prod.yml` 默认空，必须由 `CORS_ALLOWED_ORIGINS` 注入实际前端来源；为空时不放行任何跨域请求。同域反代部署下浏览器请求同源，不触发跨域校验。
- **生产配置**：`prod` profile 不提供默认数据库账号/口令与 JWT 密钥（`DB_USERNAME`/`DB_PASSWORD`/`JWT_SECRET` 缺失或 JWT 不合规拒绝启动），关闭 MyBatis SQL stdout 打印，仅暴露 Actuator `health`（且 Nginx 默认不对外暴露 `/actuator`）；`DB_URL` 未被 `application-prod.yml` 覆盖，必须显式配置（否则回退 `application.yml` 的本地 `localhost:3306` 默认），生产应使用 TLS（`sslMode=VERIFY_CA&trustCertificateKeyStoreUrl=...` 或 `sslMode=REQUIRED`）且不要开启 `allowMultiQueries`；本地 `application.yml` 默认串已移除 `allowMultiQueries`、保留 `useSSL=false` 仅用于本地。
- **Nginx**：`X-Content-Type-Options: nosniff`、`X-Frame-Options: SAMEORIGIN`、`Referrer-Policy: no-referrer` 默认开启；`POST /login`、`POST /register` 按 `$binary_remote_addr` 限流（`limit_req_zone` 10r/s，`burst=20 nodelay`，超限 429）；CSP 以注释形式给出（含保守 Report-Only 建议；wangEditor/Element Plus 需内联样式，确认无违规后再启用）；HSTS 只在 HTTPS 有意义，容器 Nginx 仅监听 HTTP 80，故以注释给出，应在终止 TLS 的 SLB/宿主 Nginx 上下发；`server_tokens off`。
- **容器加固**：Compose 三服务均 `no-new-privileges:true` 并设 `mem_limit`/`pids_limit`；`backend` 非 root + `cap_drop: ALL`，`frontend` 仅保留 Nginx 启动所需 `CHOWN/SETGID/SETUID/NET_BIND_SERVICE`，`mysql` 不做 `cap_drop`。
- **密钥管理**：`deploy/.env` 属敏感文件，不要提交到 git、不要外发；本模板只放占位值。

**已知限制**

- **搜索仍是 LIKE**：博客搜索为 MySQL `LIKE '%关键词%'` 模糊匹配（标题/正文及部分名称字段），未接入全文索引/ES；数据量大时性能有限，且不支持中文分词与相关性排序。
- **@ 通知未实现**：通知类型为评论/回复/点赞/收藏/报名/系统等，**没有 @ 提及提醒**（旧文档中的「@ 通知」表述已修正）。
- 无自助找回密码（仅登录后修改密码或管理员处理）；登录限流为进程内内存实现（重启清零、多实例不共享），上多实例前需迁 Redis。
- 登录**不设图形验证码**：前端不再做本地假校验，仅依赖服务端账号+IP 失败限流（15 分钟内失败 5 次锁定 15 分钟）；如需验证码须由后端生成并校验（见检测报告 P1-9）。
- 上传文件存本地磁盘卷（`buzhihu_uploads`），未接对象存储；前端文件历史路径 `/files/**` 由后端直出。
- 前端 CSP 默认未启用；HSTS 仅在 HTTPS 有效（由前置 SLB 或宿主 Nginx 的 HTTPS server 下发）；HTTPS 需自行在前置 SLB 或宿主 Nginx 终止 TLS。
- 后端已有自动化测试：`src/test` 下 35 个测试类、364 项测试（JUnit 5 + Mockito），`mvn test` 可跑，CI 运行 `mvn -B verify`；前端暂无自动化测试脚本，以 `npm run build` 与接口冒烟回归为主。

## ✅ 测试与 CI

- **CI**：[`.github/workflows/ci.yml`](./.github/workflows/ci.yml)，在 push 到 `main` / `upgrade/prod-hardening` 及 `pull_request` 到 `main` 时触发：
  - `backend`：JDK 17（temurin）+ Maven 缓存，在 `buzhihu_project/springboot` 下执行 `mvn -B verify`（先运行 35 个测试类 / 364 项测试，再打包可执行 jar），并上传 `target/*.jar` 产物；
  - `frontend`：Node 20 + npm 缓存，在 `buzhihu_project/vue` 下执行 `npm ci --no-audit --no-fund`、`npm run build`（Vite → `dist/`），并上传 `dist` 产物。
  - `deploy-config`：用占位环境变量分别执行 `docker compose -f deploy/docker-compose.yml config -q` 与叠加 `-f deploy/docker-compose.dev.yml` 的 `config -q`，静态校验 Compose 配置（不启动容器、不构建镜像、不需要 Docker 守护进程）。
- 徽章见页面顶部（`main` 分支 CI 状态）。
- 后端测试现状：35 个测试类、364 项测试（JUnit 5 + Mockito；`src/test`），最近一次本地结果为 `Tests run: 364, Failures: 0, Errors: 0, Skipped: 0`。
- **本地验证命令**：
  ```bash
  # 后端（运行全部测试并打包；只跑测试可用 mvn -B test）
  cd buzhihu_project/springboot && mvn -B verify
  # 前端
  cd buzhihu_project/vue && npm ci --no-audit --no-fund && npm run build
  # 部署配置静态校验
  docker compose -f deploy/docker-compose.yml --env-file deploy/.env.example config
  ```

## 📌 当前状态

- [x] 后端升级 Spring Boot 3.5.16 + Java 17（MyBatis 3 / PageHelper 2 / Flyway / Validation / Actuator）
- [x] 前端升级 Vue 3 + Vue Router 4 + Element Plus + Vite（Node 20+）
- [x] 安全加固：JWT 仅 Header、改密失效旧 token、BCrypt、DTO 校验、上传白名单与 20MB 上限、分页上限、CORS 白名单、prod 关闭 SQL 打印
- [x] 数据库迁移 Flyway 化（V1 基线 / V2 安全升级 / V3 审计加固索引 / V4 P2 加固 / V5 删冗余索引）
- [x] Docker 化部署（`deploy/` 多阶段 Dockerfile、Nginx 分流、Compose 一键启动）
- [x] GitHub Actions CI（后端测试+打包 + 前端构建 + Compose 配置校验）
- [x] 后端单元/切片测试（35 个测试类 / 364 项；`mvn test` 可跑，CI 执行 `mvn -B verify`）
- [ ] 全文搜索（目前为 LIKE 模糊匹配）、@ 提及通知、找回密码、对象存储等（见「规划方向」）

详细的问题排查与架构决策过程见 [`项目体检报告.md`](./项目体检报告.md)，部署运维细节见 [`docs/DEPLOY.md`](./docs/DEPLOY.md)。

## 📌 规划中的方向

- 标签独立建模（标签云 / 点击筛选）
- 全文搜索（MySQL FULLTEXT → Elasticsearch / Meilisearch）
- @ 提及通知、找回密码（邮箱验证码）
- 草稿箱与定时发布
- 对象存储（OSS/COS/MinIO）与 Redis（多实例限流/会话撤销）
- 产品文案去脚手架化（更名 / 视觉统一）

## 📄 License

[MIT License](LICENSE) · Copyright (c) 2026 Lefan Ma
