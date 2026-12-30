# 不止乎整改独立复核（Round 2）

> 复核任务：t11 / review-round-2  
> 复核对象：t10 repair-round-2，并回查 t6、t7、t8  
> 复核方式：异源只读代码审查 + 专用测试库运行探针 + 独立构建  
> 结论：**needs_revision，不通过**

## 1. 总结

t10 已真实修复 t8 的 F-01～F-07 主问题：活动 ADMIN/System owner 不再错写为 USER、报名删除回补计数、用户级联清理、DELETE 举报历史保留、非可信 XFF 不再绕过限流、评论通知故障隔离、生产构建去除 localhost。

但本轮新增双表同号专项用例后，发现 **R-109 与 R-111 仍各有一条关键路径未闭环**：

1. `ADMIN.id=N` 处理 `USER.id=N` 的举报时，系统把举报人回执误判为“自己通知自己”，回执数为 0。
2. 删除 `USER.id=N` 时，会按裸 `actor_id=N` 删除 `ADMIN.id=N` 发给其他用户的系统通知，实测其他接收人的通知由 1 变 0。

独立探针共 **12 项：10 PASS / 2 FAIL**。两条失败均可在当前代码稳定复现，故不能判定本轮闭环。

## 2. Round 1 七项修复复核

| 原发现 | 本轮代码证据 | 独立结果 |
|---|---|---|
| F-01 活动错封同号 USER | `ActivityService.java:69-74` 仅 USER 写 owner；`ReportService.java:103-109` 无 USER owner 的 BAN 在写库前返回参数错误 | PASS：ADMIN 活动 `user_id=NULL`，BAN code=400，user.id=1 status=0 |
| F-02 报名计数漂移 | `ActivitySignService.java:100-129` 先取报名、按受影响行数回补；`UserService.java:115-121` 用户级联逐条回补 | PASS：32 并发仅 1 成功；12 并发取消行/计数均 0；管理员删报名行/计数均 0 |
| F-03 用户通知/举报孤儿 | `UserService.java:122-128` 清接收人、触发人和举报；Mapper 方法均存在 | 主路径 PASS；但触发人清理引入 F-09 跨角色误删 |
| F-04 DELETE 举报历史被删 | `ReportMapper.xml:35-43` 目标删除仅清 status=0；已处理记录保留 | PASS：DELETE 后 report=1，我的举报可见 handleResult=DELETE |
| F-05 伪造 XFF 绕限流 | `WebController.java:41-65` 默认 remoteAddr，仅 trusted-proxies 解析转发头 | PASS：同 XFF 与改伪造 XFF 均 429 |
| F-06 生产 localhost | `request.js:5-9`、`main.js:17` 生产走同源相对基址 | PASS：npm build 成功；dist 的 JS/HTML/CSS/JSON 中 localhost:9091 命中 0 |
| F-07 通知异常回滚评论 | `CommentService.java:49-56` try/catch 并记录 warn | PASS：数据库触发器强制通知 INSERT 失败，评论 code=200 且落库 1 行 |

## 3. 05 清单本轮必选项总矩阵

未受 t10 影响的项目沿用 t8 已独立验证证据，并再次实读当前代码；t10 涉及项目以本轮新探针为准。

| 编号 | Round 2 结论 | 当前证据 |
|---|---|---|
| R-B1 | 通过 | `JwtProperties.java:31-51` 启动校验非空、长度、弱口令和历史默认特征；`application.yml:36-39` 无固定 fallback；t8 旧密钥自签 401 |
| R-B2 | 通过 | `UserMapper.xml:90-103` 仅资料白名单；t8 已验证 role/status/password/username/create_time 均不变 |
| R-101 | 通过（代码与 t8 负向） | `JwtInterceptor.java:53-87` 先 verify，再 decode、角色白名单、查库、status、requireAdmin |
| R-102 | 通过 | `WebController.java:119-139` 按认证上下文角色分派；t8 已验证 body.role=ADMIN 不改管理员口令 |
| R-103 | 通过 | 多步写事务仍在；本轮通知触发器故障下评论仍成功落库 |
| R-104 | 通过 | 原子占位、唯一键、受影响行数回补；32 并发、12 并发取消、管理删除、用户级联均通过 |
| R-105 | 通过（采用 System 活动策略） | `ActivityService.java:69-74` ADMIN/System owner=null；无 USER owner 时 BAN 明确拒绝，不错封 |
| R-106 | 通过 | `ActivityService.java:155-181` 装配；匿名详情返回 `[false,false,1,0]` |
| R-107 | 通过（代码） | `BlogDetail.vue:224-228` 仅登录且非本人调用 `/follow/isFollowing` |
| R-108 | 通过 | 生产 request 与上传基址均为同源相对路径；生产产物 localhost:9091 命中 0 |
| R-109 | **部分失败** | 主级联通过，但 `UserService.java:124` 按裸 actor_id 清通知，实测误删 ADMIN 给其他用户的通知 |
| R-110 | 通过（代码） | `UserService.java:131-149` ban/unban 校验 USER；`JwtInterceptor.java:81-82` 每请求检查 status |
| R-111 | **部分失败** | DELETE tombstone 通过；但 `ReportService.java:137-142` 与 `NotificationService.java:45-47` 的同号比较使回执丢失 |
| R-112 | 通过 | 非可信 XFF 锁定与绕过尝试均 429 |
| R-113 | 通过 | 正文关键词“基本用法”命中 blog.id=1 |

## 4. 必须返工的新发现

### F-08（高）R-111：ADMIN 与举报人同号时，举报回执被静默跳过

**代码链**

- `ReportService.java:137-142`：`!reporterId.equals(currentUser.getId())` 直接比较 USER 与 ADMIN 的裸数值 id。
- `ReportService.java:149-152`：将 ADMIN id 作为 SYSTEM 通知 actorId。
- `NotificationService.java:45-47`：`recipientId.equals(actorId)` 再跳一次，没有角色维度。

**独立复现**

1. 创建 USER.id=46，并创建与之同号的 ADMIN.id=46。
2. USER.46 举报他人博客，ADMIN.46 执行 IGNORE。
3. 举报处理成功，但 `notification` 中该用户对应 `type=SYSTEM` 回执为 **0**。

这直接违反 R-111“IGNORE 也回执、处理结果通知举报人”。默认种子 admin.id=1 与 zhangsan user.id=1 也满足同号条件，因此不是边缘测试数据才会发生。

**具体修法**

- 不得用裸数值 id 判断跨角色“自己通知自己”。SYSTEM 通知使用明确的系统发送者语义：可新增 `createSystem(recipientId, module, fid, content)`，允许 actorId=null，并仅对真正的 USER→USER 同号通知做自通知跳过；或局部增加 actorRole。
- 删除 `ReportService.java:138` 的跨角色等值拦截，确保 IGNORE/DELETE/BAN 都给举报人回执。
- 增加同号 ADMIN/USER 的三动作回执测试，并断言 recipient 正确、actor 展示不串到同号 USER。

### F-09（高）R-109：删除用户会误删同号 ADMIN 发给其他用户的系统通知

**代码链**

- `ReportService.java:126,132,141` 将当前 ADMIN id 写入通知 actor_id。
- `UserService.java:122-124` 删除 USER 时无条件执行 `notificationMapper.deleteByActorId(id)`。
- `NotificationMapper.java:42-44` 对应 SQL 为 `delete from notification where actor_id=#{userId}`，无角色或类型限制。

**独立复现**

1. ADMIN.46 处理 USER.47 的举报，USER.47 收到 SYSTEM 通知，`actor_id=46`，处理前计数=1。
2. 删除同号的 USER.46，而不是 ADMIN.46。
3. USER.47 的该通知计数由 **1 变 0**，发生跨用户、跨角色数据误删。

**具体修法**

- 与 F-08 一起明确通知 actor 的角色来源。SYSTEM 通知不得占用 USER actor_id 命名空间。
- 用户级联只能删除“确定由该 USER 产生”的通知；不能按裸 actor_id 无差别删除 SYSTEM/ADMIN 通知。
- 增加前置夹具：同号 ADMIN 给另一 USER 的系统通知，在删除 USER 后必须仍然存在；同时该 USER 自己产生的 COMMENT/LIKE 等通知仍被清理。

## 5. 独立验证记录

| 命令/动作 | 结果 |
|---|---|
| `mvn clean test -Dmaven.repo.local=D:/DSH/DSH_project/buzhihu_project/_m2repo` | BUILD SUCCESS，77 源文件编译；`No sources to compile`（testCompile）、`No tests to run` |
| `npm run build` | exit 0，13.68s；只有既有体积/Browserslist 警告 |
| dist 检索 `localhost:9091` | JS/HTML/CSS/JSON 全量扫描，0 命中 |
| 初始化 `xm-blog-t11` | manager.sql 整体导入成功，13 表；uk_activity_user 与 sign_count 均存在 |
| 19096 + 独立 JWT_SECRET + xm-blog-t11 启动 | Spring Boot 启动成功 |
| `python audit/recheck/t11_runtime_probe.py` | **12 项，10 PASS / 2 FAIL**；原始结果见 `t11-runtime-probe.json` |
| 清理 | 临时服务已停止；xm-blog-t11 已删除并核验不存在 |

## 6. 范围与遗留说明

- A-01～A-05 未被擅自实施：未合并 admin/user，未重建多态互动/标签/搜索架构，未重排 utils↔service 依赖。F-08/F-09 要求的是 R-109/R-111 的局部角色语义修复，不要求合表。
- 未修改任何业务代码；新增仅为本报告、独立探针及结构化结果。
- `mvn clean test` 虽成功，项目仍为 0 自动化测试。建议将本轮 12 项探针，尤其两个同号用例，固化为可重复集成测试，避免再次只验证不同 ID 的“顺利路径”。
