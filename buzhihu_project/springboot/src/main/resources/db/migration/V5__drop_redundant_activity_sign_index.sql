-- V5：删除冗余索引
-- 背景：V4 为 activity_sign 新增了 idx_activity_sign_activity(activity_id)，但 V1 基线里
--       已有唯一键 uk_activity_user(activity_id, user_id)，其最左前缀就是 activity_id，
--       该单列索引完全冗余（InnoDB 可直接用唯一键的最左前缀满足按 activity_id 的查询）。
-- 处理：仅删除冗余单列索引，保留 uk_activity_user（含 activity_id 前缀查找与防重复报名）与 idx_activity_sign_user。
DROP INDEX `idx_activity_sign_activity` ON `activity_sign`;
