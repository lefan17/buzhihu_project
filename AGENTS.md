# AGENTS.md · buzhihu_project

## 这是什么

「不止乎」内容社区（博客 + 活动），课设级：**Spring Boot 2.5.9 / Java 8 / Maven** 后端 + **Vue 2.6 / Element UI** 前端 + MySQL。闭环：内容创作 → 互动 → 运营 → 治理 → 后台看板。

## 关键路径（注意两层同名目录）

```text
D:\DSH\DSH_project\buzhihu_project\        ← 外层：AGENTS.md、manager.sql、素材 zip
└─ buzhihu_project\                        ← 工程根
   ├─ springboot\  后端，端口 9091（application.yml:2），jwt 拦截器挂在 /** 但有一批白名单
   └─ vue\         前端，端口 8080（vue.config.js:5），history 路由（router/index.js）
```

## 怎么跑

1. MySQL 先导入外层 `manager.sql`（13 张表，**不导入起不来**；脚本里没有 CREATE DATABASE，库要先手工建）。
2. 后端 `mvn spring-boot:run`（或 IDEA 跑主类）→ 9091。
3. 前端 `cd vue && npm install && npm run serve` → 8080（`package.json` 里只有 `serve` / `build` 两个脚本，**没有 `npm run dev`**）。

## 硬约束

- **旧路径作废**：历史文档写 `C:\Users\lefan\DSH_project\buzhihu_project\buzhihu_project`——已整体迁到 `D:\DSH\DSH_project\`，照抄旧路径必断。
- 端口只落在两处：`springboot/src/main/resources/application.yml`（9091）与 `vue/.env.development` / `vue/.env.production` 的 `VUE_APP_BASEURL`（`http://localhost:9091`）；`vue/src/utils/request.js` 只是读 `process.env.VUE_APP_BASEURL`，改端口别去改它。
- 库名 `xm-blog` 只出现在 `application.yml` 的 JDBC URL 里。
- jwt 拦截器 `addPathPatterns("/**")`，但 `/login`、`/register`、`/files/**` 与一批只读前台接口在 exclude 名单里——加接口时先看白名单。
- `node_modules/`、`files/`、`*.zip` 是依赖/素材，不作为修改目标。

## 已知坑

- 同目录 `会话交接摘要.md` 是上一轮对话的交接记录（含已完成修改清单，且明确提示「注意两层目录」）——续接前先读它，别重复改。
- `manager.sql` 必须整体重导入，不要做增量更新，否则表结构对不上。
