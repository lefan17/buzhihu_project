-- P2-4 加固迁移（在 V1 基线 + V2 安全升级 + V3 审计索引之后执行）
-- 说明：已有库由 Flyway 顺序升级，不要重导 manager.sql。
--
-- 1) 举报去重并发兜底：同一举报人对同一目标（仅 status=0 待处理）只允许一条。
--    使用 STORED 生成列做唯一键：已处理(status=1)的历史记录 pending_key 为 NULL，
--    不参与唯一约束，因此处理回执/历史可保留，且同一目标之后可以再次举报新问题。
ALTER TABLE `report`
    ADD COLUMN `pending_key` VARCHAR(160)
        GENERATED ALWAYS AS (
            CASE WHEN `status` = 0 THEN CONCAT(`user_id`, ':', `module`, ':', `fid`) ELSE NULL END
        ) STORED COMMENT '待处理举报唯一键(生成列)',
    ADD UNIQUE KEY `uk_report_pending` (`pending_key`);

-- 2) 公告正文扩为 TEXT（原 varchar(255) 容量过小）
ALTER TABLE `notice` MODIFY COLUMN `content` TEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '内容';

-- 3) P2-3 批量聚合/状态查询所需索引（与 V2、V3 现有索引不重复）
CREATE INDEX `idx_likes_fid_module` ON `likes` (`fid`, `module`);
CREATE INDEX `idx_collect_fid_module` ON `collect` (`fid`, `module`);
CREATE INDEX `idx_activity_sign_activity` ON `activity_sign` (`activity_id`);
CREATE INDEX `idx_comment_root` ON `comment` (`root_id`);
