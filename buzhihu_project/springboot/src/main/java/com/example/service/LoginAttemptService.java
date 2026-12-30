package com.example.service;

import org.springframework.stereotype.Service;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录失败限流（防暴力破解）。
 * 以“账号 + 来源IP”为维度做短期失败窗口 + 锁定，成功即清零。
 * 纯内存实现（ConcurrentHashMap），无需新增表；重启后计数清零不影响安全基线。
 */
@Service
public class LoginAttemptService {

    /** 窗口内允许的最大失败次数 */
    private static final int MAX_FAILS = 5;
    /** 失败统计窗口：15 分钟 */
    private static final long WINDOW_MS = 15L * 60 * 1000;
    /** 触发阈值后的锁定时长：15 分钟 */
    private static final long LOCK_MS = 15L * 60 * 1000;

    private final ConcurrentHashMap<String, Entry> map = new ConcurrentHashMap<>();

    private static class Entry {
        int fails;
        long firstFailAt;
        long lockUntil;
    }

    private String key(String username, String ip) {
        String u = username == null ? "" : username.trim().toLowerCase();
        String i = ip == null ? "" : ip;
        return u + "@" + i;
    }

    /**
     * 当前是否处于锁定状态
     */
    public boolean isBlocked(String username, String ip) {
        Entry e = map.get(key(username, ip));
        if (e == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (e.lockUntil > now) {
            return true;
        }
        // 锁定已过期，清理
        if (e.lockUntil > 0 && e.lockUntil <= now) {
            map.remove(key(username, ip));
        }
        return false;
    }

    /**
     * 剩余锁定秒数（用于提示）
     */
    public long remainingLockSeconds(String username, String ip) {
        Entry e = map.get(key(username, ip));
        if (e == null || e.lockUntil <= System.currentTimeMillis()) {
            return 0;
        }
        return Math.max(1, (e.lockUntil - System.currentTimeMillis()) / 1000);
    }

    /**
     * 记录一次登录失败
     */
    public void onFailure(String username, String ip) {
        String k = key(username, ip);
        long now = System.currentTimeMillis();
        map.compute(k, (key, e) -> {
            if (e == null) {
                e = new Entry();
                e.firstFailAt = now;
            }
            // 窗口过期则重新计数
            if (now - e.firstFailAt > WINDOW_MS) {
                e.fails = 0;
                e.firstFailAt = now;
            }
            e.fails++;
            if (e.fails >= MAX_FAILS) {
                e.lockUntil = now + LOCK_MS;
            }
            return e;
        });
    }

    /**
     * 登录成功后清零
     */
    public void onSuccess(String username, String ip) {
        map.remove(key(username, ip));
    }
}
