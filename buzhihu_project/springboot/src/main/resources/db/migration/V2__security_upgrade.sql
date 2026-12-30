ALTER TABLE `user` ADD COLUMN `token_version` INT NOT NULL DEFAULT 0 COMMENT '令牌版本，改密递增';
ALTER TABLE `admin` ADD COLUMN `token_version` INT NOT NULL DEFAULT 0 COMMENT '令牌版本，改密递增';

CREATE UNIQUE INDEX `uk_user_username` ON `user` (`username`);
CREATE UNIQUE INDEX `uk_category_name` ON `category` (`name`);
CREATE INDEX `idx_blog_user_category_date` ON `blog` (`user_id`, `category_id`, `date`);
CREATE INDEX `idx_comment_fid_module_root` ON `comment` (`fid`, `module`, `root_id`);
CREATE INDEX `idx_activity_sign_user` ON `activity_sign` (`user_id`);
CREATE INDEX `idx_likes_user` ON `likes` (`user_id`);
CREATE INDEX `idx_collect_user` ON `collect` (`user_id`);
CREATE INDEX `idx_follow_follow_id` ON `follow` (`follow_id`);
