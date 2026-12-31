package com.example.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * LoginAttemptService 单元测试（纯内存失败限流）。
 * 验证点：初始不锁定；窗口内失败达 5 次触发锁定；按“账号+IP”隔离；用户名大小写/首尾空白归一；
 * 成功登录清零；失败窗口过期后重新计数；锁定期满后自动解除并清理条目；空值不抛异常。
 */
class LoginAttemptServiceTest {

    private LoginAttemptService service;

    @BeforeEach
    void setUp() {
        service = new LoginAttemptService();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> internalMap() throws Exception {
        Field f = LoginAttemptService.class.getDeclaredField("map");
        f.setAccessible(true);
        return (Map<String, Object>) f.get(service);
    }

    private Object entry(String key) throws Exception {
        return internalMap().get(key);
    }

    private void setLong(Object target, String fieldName, long value) throws Exception {
        Field f = target.getClass().getDeclaredField(fieldName);
        f.setAccessible(true);
        f.setLong(target, value);
    }

    @Test
    @DisplayName("初始状态：任意账号+IP 均未锁定，剩余锁定秒数为 0")
    void freshSubjectIsNotBlocked() {
        assertThat(service.isBlocked("alice", "127.0.0.1")).isFalse();
        assertThat(service.remainingLockSeconds("alice", "127.0.0.1")).isEqualTo(0);
    }

    @Test
    @DisplayName("失败 4 次不锁定，第 5 次达到阈值立即锁定，剩余锁定秒数在 (0, 900] 内")
    void fifthFailureTriggersLock() {
        for (int i = 1; i <= 4; i++) {
            service.onFailure("alice", "127.0.0.1");
            assertThat(service.isBlocked("alice", "127.0.0.1")).as("第 %d 次失败后不应锁定", i).isFalse();
        }
        assertThat(service.remainingLockSeconds("alice", "127.0.0.1")).isEqualTo(0);

        service.onFailure("alice", "127.0.0.1");

        assertThat(service.isBlocked("alice", "127.0.0.1")).isTrue();
        assertThat(service.remainingLockSeconds("alice", "127.0.0.1")).isBetween(1L, 900L);
    }

    @Test
    @DisplayName("维度隔离：同一账号换 IP、同一 IP 换账号均不受锁定影响")
    void lockIsIsolatedByUsernameAndIp() {
        for (int i = 0; i < 5; i++) {
            service.onFailure("alice", "1.1.1.1");
        }

        assertThat(service.isBlocked("alice", "1.1.1.1")).isTrue();
        assertThat(service.isBlocked("alice", "2.2.2.2")).isFalse();
        assertThat(service.isBlocked("bob", "1.1.1.1")).isFalse();
    }

    @Test
    @DisplayName("用户名归一化：大小写与首尾空白不同的同一账号共享计数")
    void usernameIsCaseInsensitiveAndTrimmed() {
        for (int i = 0; i < 5; i++) {
            service.onFailure("  Alice ", "127.0.0.1");
        }

        assertThat(service.isBlocked("alice", "127.0.0.1")).isTrue();
        assertThat(service.isBlocked("ALICE ", "127.0.0.1")).isTrue();
    }

    @Test
    @DisplayName("成功登录清零：清零后可重新累计 4 次失败而不锁定，第 5 次才锁定")
    void successResetsFailureCounter() {
        for (int i = 0; i < 4; i++) {
            service.onFailure("alice", "127.0.0.1");
        }
        service.onSuccess("alice", "127.0.0.1");

        assertThat(service.isBlocked("alice", "127.0.0.1")).isFalse();
        assertThat(service.remainingLockSeconds("alice", "127.0.0.1")).isEqualTo(0);

        for (int i = 0; i < 4; i++) {
            service.onFailure("alice", "127.0.0.1");
        }
        assertThat(service.isBlocked("alice", "127.0.0.1")).isFalse();

        service.onFailure("alice", "127.0.0.1");
        assertThat(service.isBlocked("alice", "127.0.0.1")).isTrue();
    }

    @Test
    @DisplayName("成功登录也可解除已有锁定（删除计数条目）")
    void successClearsExistingLock() {
        for (int i = 0; i < 5; i++) {
            service.onFailure("alice", "127.0.0.1");
        }
        assertThat(service.isBlocked("alice", "127.0.0.1")).isTrue();

        service.onSuccess("alice", "127.0.0.1");

        assertThat(service.isBlocked("alice", "127.0.0.1")).isFalse();
        assertThat(service.remainingLockSeconds("alice", "127.0.0.1")).isEqualTo(0);
    }

    @Test
    @DisplayName("失败统计窗口 15 分钟：超过窗口后旧计数清零，重新从 1 开始累计")
    void failureWindowExpiryResetsCounter() throws Exception {
        for (int i = 0; i < 4; i++) {
            service.onFailure("alice", "127.0.0.1");
        }
        Object entry = entry("alice@127.0.0.1");
        assertThat(entry).isNotNull();
        // 把首次失败时间回拨 16 分钟，模拟窗口过期
        setLong(entry, "firstFailAt", System.currentTimeMillis() - 16L * 60 * 1000);

        // 第 5 次失败发生在窗口外：计数应重置为 1，不触发锁定
        service.onFailure("alice", "127.0.0.1");
        assertThat(service.isBlocked("alice", "127.0.0.1")).isFalse();

        // 再失败 4 次（累计 5 次）才锁定
        for (int i = 0; i < 3; i++) {
            service.onFailure("alice", "127.0.0.1");
        }
        assertThat(service.isBlocked("alice", "127.0.0.1")).isFalse();
        service.onFailure("alice", "127.0.0.1");
        assertThat(service.isBlocked("alice", "127.0.0.1")).isTrue();
    }

    @Test
    @DisplayName("锁定期 15 分钟：lockUntil 过期后 isBlocked 返回 false 并清理条目")
    void lockExpiryClearsEntry() throws Exception {
        for (int i = 0; i < 5; i++) {
            service.onFailure("alice", "127.0.0.1");
        }
        Object entry = entry("alice@127.0.0.1");
        assertThat(entry).isNotNull();
        setLong(entry, "lockUntil", System.currentTimeMillis() - 1000L);

        assertThat(service.isBlocked("alice", "127.0.0.1")).isFalse();
        assertThat(internalMap()).doesNotContainKey("alice@127.0.0.1");
        assertThat(service.remainingLockSeconds("alice", "127.0.0.1")).isEqualTo(0);
    }

    @Test
    @DisplayName("username/ip 为 null 时不抛异常，并归入同一空键计数")
    void nullInputsHandledWithoutException() {
        for (int i = 0; i < 4; i++) {
            service.onFailure(null, null);
        }
        assertThat(service.isBlocked(null, null)).isFalse();

        service.onFailure(null, null);

        assertThat(service.isBlocked(null, null)).isTrue();
        assertThat(service.isBlocked("", "")).isTrue();
        service.onSuccess(null, null);
        assertThat(service.isBlocked(null, null)).isFalse();
    }
}
