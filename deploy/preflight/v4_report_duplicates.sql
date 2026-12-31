-- ============================================================
-- 不止乎 · V4 迁移前置预检：report 表重复的待处理举报（只读）
--
-- 背景：V4__p2_hardening.sql 为 report 表新增生成列 pending_key 与唯一键 uk_report_pending，
--       保证同一举报人对同一目标（module + fid 相同的博客/活动/评论）只有一条待处理（status=0）举报。
--       如果历史数据里已经有重复的待处理举报，迁移会因唯一键冲突失败；后端启动时会由
--       FlywayPrecheckConfig 提前拦截并给出重复组数（不执行迁移）。
--
-- 用法（只读，不修改数据）：
--   mysql -h <host> -u <user> -p <database> < deploy/preflight/v4_report_duplicates.sql
-- 若查出重复组，请先核对明细，再按文件末尾「清理步骤」在备份后由人工执行。
-- ============================================================

-- 1) 重复组总数（与后端启动日志中「存在 N 组重复的待处理举报」一致）
SELECT COUNT(*) AS duplicate_groups
FROM (
    SELECT user_id, module, fid
    FROM report
    WHERE status = 0
    GROUP BY user_id, module, fid
    HAVING COUNT(*) > 1
) d;

-- 2) 重复组明细：MAX(id) 为默认保留的最新一条（keep_id），其余 id 为待清理项
SELECT user_id, module, fid,
       COUNT(*) AS pending_count,
       MAX(id) AS keep_id,
       GROUP_CONCAT(id ORDER BY id SEPARATOR ',') AS all_ids
FROM report
WHERE status = 0
GROUP BY user_id, module, fid
HAVING COUNT(*) > 1;

-- ============================================================
-- 清理步骤（人工操作：先备份数据库/表，再在事务中执行并核对行数）
--
-- START TRANSACTION;
--
-- -- 方案 A（推荐，保留历史记录）：每组保留 id 最大（最新）的一条仍为待处理，
-- -- 其余标记为已处理-重复合并（status=1，handle_result='DUPLICATE'），不物理删除历史。
-- UPDATE report r
-- JOIN (
--     SELECT user_id, module, fid, MAX(id) AS keep_id
--     FROM report
--     WHERE status = 0
--     GROUP BY user_id, module, fid
--     HAVING COUNT(*) > 1
-- ) d ON r.user_id = d.user_id AND r.module = d.module AND r.fid = d.fid
-- SET r.status = 1,
--     r.handle_result = 'DUPLICATE',
--     r.handle_time = DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s')
-- WHERE r.status = 0 AND r.id <> d.keep_id;
--
-- -- 核对：受影响行数应等于上方所有重复组 (pending_count - 1) 之和；duplicate_groups 再查应为 0。
-- -- 确认无误后 COMMIT; 否则 ROLLBACK;
--
-- 说明：
--  - 若业务希望保留最早一条，把 MAX(id) 换成 MIN(id)，清理条件改为 r.id <> d.keep_id 仍适用。
--  - 这是数据治理决定：合并重复的待处理举报不会自动删除任何内容或封禁用户。
--  - 清理完成且 duplicate_groups = 0 后重启后端，Flyway 会自动执行 V4（生成列/唯一键）与 V5（删除冗余索引）。
-- ============================================================
