package com.example.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Mapper 安全相关 SQL 注解契约测试（无需数据库，直接读取注解文本做结构性断言）。
 * 验证点：改密 SQL 同时更新 password 并 token_version+1；报名名额 SQL 原子条件防超卖；
 * 取消报名回补名额不小于 0；删用户级联通知显式排除 SYSTEM 通知。
 */
class MapperSecurityContractTest {

    @Test
    @DisplayName("UserMapper.updatePasswordAndIncrementTokenVersion：按 id 更新 BCrypt 密码并 token_version = token_version + 1")
    void userPasswordSqlIncrementsTokenVersion() throws Exception {
        Update update = UserMapper.class
                .getMethod("updatePasswordAndIncrementTokenVersion", Integer.class, String.class)
                .getAnnotation(Update.class);

        assertThat(update).isNotNull();
        String sql = update.value()[0].toLowerCase();
        assertThat(sql).contains("update user set password = #{password}");
        assertThat(sql).contains("token_version = token_version + 1");
        assertThat(sql).contains("where id = #{id}");
    }

    @Test
    @DisplayName("AdminMapper.updatePasswordAndIncrementTokenVersion：按 id 更新 BCrypt 密码并 token_version = token_version + 1")
    void adminPasswordSqlIncrementsTokenVersion() throws Exception {
        Update update = AdminMapper.class
                .getMethod("updatePasswordAndIncrementTokenVersion", Integer.class, String.class)
                .getAnnotation(Update.class);

        assertThat(update).isNotNull();
        String sql = update.value()[0].toLowerCase();
        assertThat(sql).contains("update admin set password = #{password}");
        assertThat(sql).contains("token_version = token_version + 1");
        assertThat(sql).contains("where id = #{id}");
    }

    @Test
    @DisplayName("ActivityMapper.incrementSignCount：原子占用名额，满员/不存在返回 0，max_count=0 表示不限")
    void incrementSignCountIsAtomicCapacityGuard() throws Exception {
        Update update = ActivityMapper.class
                .getMethod("incrementSignCount", Integer.class)
                .getAnnotation(Update.class);

        assertThat(update).isNotNull();
        String sql = update.value()[0].toLowerCase();
        assertThat(sql).contains("sign_count = sign_count + 1");
        assertThat(sql).contains("id = #{activityid}");
        assertThat(sql).contains("max_count is null or max_count = 0 or sign_count < max_count");
    }

    @Test
    @DisplayName("ActivityMapper.decrementSignCount：回补名额时用 greatest(..., 0) 保证不小于 0")
    void decrementSignCountNeverGoesNegative() throws Exception {
        Update update = ActivityMapper.class
                .getMethod("decrementSignCount", Integer.class)
                .getAnnotation(Update.class);

        assertThat(update).isNotNull();
        String sql = update.value()[0].toLowerCase();
        assertThat(sql).contains("greatest(sign_count - 1, 0)");
        assertThat(sql).contains("where id = #{activityid}");
    }

    @Test
    @DisplayName("NotificationMapper.deleteByActorId：清理 actor 通知时显式排除 type='SYSTEM'")
    void deleteByActorIdExcludesSystemNotifications() throws Exception {
        Delete delete = NotificationMapper.class
                .getMethod("deleteByActorId", Integer.class)
                .getAnnotation(Delete.class);

        assertThat(delete).isNotNull();
        String sql = delete.value()[0].toLowerCase();
        assertThat(sql).contains("actor_id = #{userid}");
        assertThat(sql).contains("type is null or type <> 'system'");
    }
}
