package com.example.common.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Flyway V4 前置预检单元测试（mock JdbcTemplate，不发真实 SQL）：
 * 覆盖 report 表不存在、已升级（有 pending_key）、无重复、有重复拦截四种分支。
 * 真实 MySQL 上的迁移路径（空库 / V3 快照 / 重复待处理）另在人工验证阶段实测。
 */
@ExtendWith(MockitoExtension.class)
class FlywayPrecheckTest {

    @Mock
    private JdbcTemplate jdbc;

    private void stubCounts(Long... counts) {
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(counts[0], java.util.Arrays.copyOfRange(counts, 1, counts.length));
    }

    @Test
    @DisplayName("空库首次迁移：report 表不存在 → 直接放行，不再查列与重复")
    void skipsWhenReportTableMissing() {
        stubCounts(0L);

        FlywayPrecheckConfig.checkPendingReportDuplicates(jdbc);

        verify(jdbc, times(1)).queryForObject(anyString(), eq(Long.class));
        verifyNoMoreInteractions(jdbc);
    }

    @Test
    @DisplayName("已完成 V4（report 存在 pending_key 列）→ 放行，不再查重复")
    void skipsWhenPendingKeyColumnExists() {
        stubCounts(1L, 1L);

        FlywayPrecheckConfig.checkPendingReportDuplicates(jdbc);

        verify(jdbc, times(2)).queryForObject(anyString(), eq(Long.class));
        verifyNoMoreInteractions(jdbc);
    }

    @Test
    @DisplayName("report 存在且无 pending_key，但没有重复待处理举报 → 放行")
    void passesWhenNoPendingDuplicates() {
        stubCounts(1L, 0L, 0L);

        FlywayPrecheckConfig.checkPendingReportDuplicates(jdbc);

        verify(jdbc, times(3)).queryForObject(anyString(), eq(Long.class));
        verifyNoMoreInteractions(jdbc);
    }

    @Test
    @DisplayName("report 存在且无 pending_key，有重复待处理举报 → 抛出带组数与处理指引的 IllegalStateException 中止启动")
    void blocksWhenPendingDuplicatesExist() {
        stubCounts(1L, 0L, 3L);

        assertThatThrownBy(() -> FlywayPrecheckConfig.checkPendingReportDuplicates(jdbc))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("存在 3 组重复的待处理")
                .hasMessageContaining("deploy/preflight/v4_report_duplicates.sql")
                .hasMessageContaining("status=0");
        verify(jdbc, times(3)).queryForObject(anyString(), eq(Long.class));
        verifyNoMoreInteractions(jdbc);
    }
}
