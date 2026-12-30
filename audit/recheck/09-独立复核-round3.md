# 不止乎整改独立复核（Round 3）

> 复核任务：t13 / review-round-3  
> 复核对象：t12 repair-round-3，并回归 t6～t11 的全部本轮必选项  
> 复核方式：异源代码实读 + 独立构建 + 专用测试库 15 项运行探针  
> 结论：**pass，通过本轮闭环复核**

## 1. 总结

t12 对 F-08/F-09 的修复真实落地，且未通过合并 admin/user 双表规避问题。系统通知已改用独立 `createSystem` 语义，ADMIN 不再占用 USER 的 `actor_id` 命名空间；用户级联在保留系统通知的同时，仍能清理该 USER 产生的普通互动通知。

独立运行探针 **15 项全部 PASS（15/15，0 失败）**，覆盖前两轮失败路径、32 并发报名、并发取消、级联、举报 tombstone、同号三动作回执、通知故障注入、XFF 限流、活动字段和正文搜索。未发现新的 Blocker 或关键 P1 回归。

## 2. F-08/F-09 代码复核

### F-08：同号 ADMIN/USER 的举报回执

- `ReportService.java:136-145` 已移除跨角色裸 id 等值拦截，只要 reporterId 非空就回执。
- `ReportService.java:151-155` 的作者/举报人通知统一调用 `createSystem`。
- `NotificationService.java:61-78` 新增系统通知入口，固定 `actorId=null`、`type=SYSTEM`。
- `NotificationService.java:42-59` 的同号跳过仅保留在 USER→USER 的 `create()`，系统路径不再经过该判断。

独立实测同号 ADMIN.id=46 / USER.id=46：

| 动作 | handle code | 举报人 SYSTEM 回执 | 其他断言 |
|---|---:|---:|---|
| IGNORE | 200 | 1 | actor_id=NULL |
| DELETE | 200 | 1 | 内容删除与回执可同时成立 |
| BAN | 200 | 1 | 作者正确封禁，复核后已解封清理 |

### F-09：删 USER 时系统通知保留与普通通知清理

- `UserService.java:122-128` 仍同时清理接收人通知与该 USER 作为 actor 的通知。
- `NotificationMapper.java:42-46` 的 `deleteByActorId` 明确排除 `type='SYSTEM'`；新建 SYSTEM 通知 actor_id 又恒为 null，形成双重防护。

独立实测：

- 同号 ADMIN 给 USER.47 的 SYSTEM 通知：删除 USER.46 前=1、删除后=1，actor_id=NULL。
- USER.46 评论 USER.47 博客产生的 COMMENT 通知：删除 USER.46 前=1、删除后=0。
- 两条路径同时满足，未以“全部保留 actor 通知”换取表面通过。

## 3. 05 清单本轮必选项结论

| 编号 | 结论 | 复核依据 |
|---|---|---|
| R-B1 | 通过 | `JwtProperties.java:31-51` fail-fast；application.yml 无固定密钥；本轮空 JWT_SECRET 启动再次失败退出，随机 96 位 hex 后正常启动 |
| R-B2 | 通过 | `UserMapper.xml:90-103` 资料白名单；t8 已实测 role/status/password/username/create_time 不可改 |
| R-101 | 通过 | `JwtInterceptor.java:53-87` 先验签再查库与角色/状态校验 |
| R-102 | 通过 | `WebController.java:119-139` 按认证角色改密；t8 body.role=ADMIN 负向通过 |
| R-103 | 通过 | 事务边界仍在；通知触发器强制失败时评论 code=200、落库=1 |
| R-104 | 通过 | 32 并发=1×200+31×5008；12 并发取消、管理删除、用户级联后报名行与 sign_count 一致 |
| R-105 | 通过 | ADMIN/System 活动 owner=NULL；BAN code=400，user.id=1 status=0，无错封 |
| R-106 | 通过 | 匿名活动详情四字段 `[false,false,1,0]` |
| R-107 | 通过 | `BlogDetail.vue:224-228` 游客不调用关注状态接口 |
| R-108 | 通过 | 前端生产构建成功；dist JS/HTML/CSS/JSON 中 localhost:9091 命中 0 |
| R-109 | 通过 | 用户内容/关系/举报/通知主级联通过；同号 SYSTEM 保留与 USER actor 清理专项通过 |
| R-110 | 通过 | `UserService.java:133-150` ban/unban；拦截器每请求校验 status |
| R-111 | 通过 | DELETE tombstone 与 myReports 可见；同号 IGNORE/DELETE/BAN 回执均通过 |
| R-112 | 通过 | 五次失败后同 XFF=429，改伪造 XFF 仍=429 |
| R-113 | 通过 | 正文关键词“基本用法”命中 blog.id=1 |

## 4. 独立验证记录

| 命令/动作 | 结果 |
|---|---|
| `mvn clean test -Dmaven.repo.local=D:/DSH/DSH_project/buzhihu_project/_m2repo` | BUILD SUCCESS，77 源文件编译；testCompile 无测试源，surefire `No tests to run` |
| `npm run build` | exit 0，15.697s；仅既有体积/Browserslist 警告 |
| 初始化 `xm-blog-t13` | manager.sql 整体导入成功，13 表；uk_activity_user 与 sign_count 均存在 |
| 19098 + 独立 JWT_SECRET + xm-blog-t13 | Spring Boot 启动成功 |
| `PROBE_ID=t13 PROBE_DB=xm-blog-t13 PROBE_BASE=http://localhost:19098 PROBE_FAIL_FAST=1 python audit/recheck/t11_runtime_probe.py` | **SUMMARY 15 15 0**；完整结果见 `t13-runtime-probe.json` |
| 清理 | 临时服务已停止；xm-blog-t13 已删除并核验不存在 |

探针已增加 `PROBE_ID/PROBE_DB/PROBE_BASE` 环境隔离及 `PROBE_FAIL_FAST=1`：任何用例失败会立即写入结果、停止后续用例并保留现场，不再先跑清理掩盖取证。

## 5. 范围与结论

- A-01～A-05 未被擅自实施：未合并双表、未重建多态互动/标签/搜索架构、未调整模块依赖。`createSystem` 是 R-109/R-111 所需局部语义修复。
- 本轮未修改业务代码；仅新增复核报告、结构化结果，并扩展既有独立探针的隔离、fail-fast 和同号三动作/通知回归用例。
- 项目自身 Maven 测试仍为 0；建议将 15 项探针固化为持续集成测试。但这不影响本轮依据独立实测作出的 **pass** 结论。
