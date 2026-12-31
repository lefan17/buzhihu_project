package com.example.utils;

import cn.hutool.core.util.ObjectUtil;
import cn.hutool.crypto.SecureUtil;
import cn.hutool.crypto.digest.BCrypt;

/**
 * 密码工具类。
 * 新密码统一使用 BCrypt 加盐哈希；为兼容历史数据，仍可校验 32 位十六进制的旧 MD5，
 * 并在登录成功后由业务层调用 {@link #isLegacy(String)} 自动升级为 BCrypt。
 */
public class PasswordUtils {

    /** 历史 MD5 密文格式：32 位十六进制 */
    private static final String MD5_PATTERN = "^[a-fA-F0-9]{32}$";

    private PasswordUtils() {
    }

    /**
     * 生成密文（BCrypt）
     */
    public static String encode(String raw) {
        if (ObjectUtil.isEmpty(raw)) {
            return raw;
        }
        return BCrypt.hashpw(raw, BCrypt.gensalt());
    }

    /**
     * 校验明文与库中密文（BCrypt 或历史 MD5）
     */
    public static boolean matches(String raw, String stored) {
        if (ObjectUtil.isEmpty(raw) || ObjectUtil.isEmpty(stored)) {
            return false;
        }
        if (stored.matches(MD5_PATTERN)) {
            return SecureUtil.md5(raw).equalsIgnoreCase(stored);
        }
        try {
            return BCrypt.checkpw(raw, stored);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 判断库中密文是否仍是历史 MD5（需要升级为 BCrypt）
     */
    public static boolean isLegacy(String stored) {
        return ObjectUtil.isNotEmpty(stored) && stored.matches(MD5_PATTERN);
    }

    /** 8-32位，且同时包含字母和数字。 */
    public static boolean isStrong(String raw) {
        return raw != null && raw.length() >= 8 && raw.length() <= 32
                && raw.matches(".*[A-Za-z].*") && raw.matches(".*\\d.*");
    }
}
