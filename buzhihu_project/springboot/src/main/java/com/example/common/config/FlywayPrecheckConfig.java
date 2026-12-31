package com.example.common.config;

import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * Flyway 迁移前置校验。
 * <p>
 * V4__p2_hardening.sql 为 report 表新增生成列 pending_key 与唯一键 uk_report_pending：同一举报人对同一目标
 * 只允许一条待处理（status=0）记录。若历史库里已存在重复的待处理举报，V4 迁移会失败且 Spring 启动中止。
 * 因此在 Flyway 迁移之前做一次只读检查：发现重复时 fail-fast，并在异常信息里给出重复组数与清理 SQL 文件位置，
 * 便于运维先治理数据再启动（正常库只多一次轻量只读查询）。
 * </p>
 */
@Configuration
public class FlywayPrecheckConfig {

    /** 重复待处理举报的只读排查与清理指引 SQL 文件（相对仓库根 / 容器内同样位于 /app 之外，需从源码仓库取） */
    public static final String PREFLIGHT_SQL_FILE = "deploy/preflight/v4_report_duplicates.sql";

    @Bean
    public FlywayMigrationStrategy flywayMigrationStrategy(DataSource dataSource) {
        return flyway -> {
            checkPendingReportDuplicates(new JdbcTemplate(dataSource));
            flyway.migrate();
        };
    }

    /**
     * V4 迁移前置检查（只读，使用 JdbcTemplate 便于单元测试）。以下情况直接放行：
     * <ul>
     *   <li>report 表不存在（空库首次迁移，V1 尚未执行）；</li>
     *   <li>report 已有 pending_key 列（已执行 V4 或更高版本）。</li>
     * </ul>
     * 否则统计 status=0 的 (user_id, module, fid) 重复组；有重复则抛出 IllegalStateException 中止启动。
     * 异常信息只包含重复组数与处理指引，不包含任何用户/举报内容数据。
     */
    public static void checkPendingReportDuplicates(JdbcTemplate jdbc) {
        Long tableCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'report'",
                Long.class);
        if (tableCount == null || tableCount == 0) {
            return;
        }
        Long columnCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND table_name = 'report' AND column_name = 'pending_key'",
                Long.class);
        if (columnCount != null && columnCount > 0) {
            return;
        }
        Long duplicateGroups = jdbc.queryForObject(
                "SELECT COUNT(*) FROM (SELECT user_id, module, fid FROM report WHERE status = 0 "
                        + "GROUP BY user_id, module, fid HAVING COUNT(*) > 1) d",
                Long.class);
        if (duplicateGroups != null && duplicateGroups > 0) {
            throw new IllegalStateException("Flyway V4 迁移被阻止：report 表存在 " + duplicateGroups
                    + " 组重复的待处理（status=0）举报（同一用户对同一内容有多条待处理记录）。"
                    + "请先按 " + PREFLIGHT_SQL_FILE
                    + " 中的只读 SQL 排查，并人工清理为每组最多一条待处理举报后重启应用执行迁移。");
        }
    }
}
