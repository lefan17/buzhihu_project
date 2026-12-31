-- V3 审计加固索引（在 V1 基线 + V2 安全升级之后执行）
-- 已逐一核对 V2__security_upgrade.sql（uk_user_username、uk_category_name、
-- idx_blog_user_category_date、idx_comment_fid_module_root、idx_activity_sign_user、
-- idx_likes_user、idx_collect_user、idx_follow_follow_id）与旧版 manager.sql
-- 既有索引（uk_activity_user、uk_likes、uk_collect、uk_follow、idx_user、idx_status），
-- 以下索引名及列组合均不重复。

-- admin.username 唯一约束（V2 未包含；旧库若存在重复管理员用户名需先清理）
CREATE UNIQUE INDEX `uk_admin_username` ON `admin` (`username`);

-- 高频关联列索引
CREATE INDEX `idx_blog_category` ON `blog` (`category_id`);
CREATE INDEX `idx_activity_user` ON `activity` (`user_id`);
CREATE INDEX `idx_comment_user` ON `comment` (`user_id`);
CREATE INDEX `idx_report_user` ON `report` (`user_id`);
CREATE INDEX `idx_notification_actor` ON `notification` (`actor_id`);
