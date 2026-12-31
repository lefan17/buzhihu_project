package com.example.utils;

import cn.hutool.crypto.SecureUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PasswordUtils 单元测试。
 * 验证点：BCrypt 加盐哈希、历史 MD5 兼容校验、isLegacy 判定、强度规则边界、空值与异常密文兜底。
 */
class PasswordUtilsTest {

    @Test
    @DisplayName("encode：生成 BCrypt 哈希且不等于明文，matches 能校验通过")
    void encodeProducesBcryptHashNotPlaintext() {
        // 验证点：密文以 $2 开头（BCrypt），不等于明文，长度 60；原密码可匹配、错误密码不匹配
        String raw = "Abc12345";
        String encoded = PasswordUtils.encode(raw);

        assertThat(encoded).startsWith("$2").hasSize(60);
        assertThat(encoded).isNotEqualTo(raw);
        assertThat(encoded).doesNotContain(raw);
        assertThat(PasswordUtils.matches(raw, encoded)).isTrue();
        assertThat(PasswordUtils.matches("Abc12346", encoded)).isFalse();
        assertThat(PasswordUtils.isLegacy(encoded)).isFalse();
    }

    @Test
    @DisplayName("encode：同一明文两次加盐结果不同，但都能通过校验")
    void encodeUsesRandomSalt() {
        // 验证点：每次 gensalt 不同 → 两个密文不同；均能匹配原密码
        String first = PasswordUtils.encode("SamePass1");
        String second = PasswordUtils.encode("SamePass1");

        assertThat(first).isNotEqualTo(second);
        assertThat(PasswordUtils.matches("SamePass1", first)).isTrue();
        assertThat(PasswordUtils.matches("SamePass1", second)).isTrue();
    }

    @Test
    @DisplayName("encode：null / 空串原样返回，不生成哈希")
    void encodeNullAndEmptyReturnAsIs() {
        assertThat(PasswordUtils.encode(null)).isNull();
        assertThat(PasswordUtils.encode("")).isEmpty();
    }

    @Test
    @DisplayName("matches：兼容历史 MD5 密文（32 位十六进制，忽略大小写）")
    void matchesLegacyMd5Hash() {
        // 验证点：md5("abc12345") 的固定值 32 位十六进制；大小写密文均可匹配，错误密码不匹配
        String md5 = SecureUtil.md5("abc12345");
        assertThat(md5).hasSize(32);
        assertThat(PasswordUtils.isLegacy(md5)).isTrue();
        assertThat(PasswordUtils.matches("abc12345", md5)).isTrue();
        assertThat(PasswordUtils.matches("abc12345", md5.toUpperCase())).isTrue();
        assertThat(PasswordUtils.matches("wrong", md5)).isFalse();
    }

    @Test
    @DisplayName("isLegacy：仅 32 位十六进制判为历史 MD5，BCrypt 与非法格式为 false")
    void isLegacyOnlyMatches32Hex() {
        assertThat(PasswordUtils.isLegacy("900150983cd24fb0d6963f7d28e17f72")).isTrue();
        assertThat(PasswordUtils.isLegacy("900150983CD24FB0D6963F7D28E17F72")).isTrue();
        assertThat(PasswordUtils.isLegacy("$2a$10$abcdefghijklmnopqrstuv")).isFalse();
        assertThat(PasswordUtils.isLegacy("abc123")).isFalse();
        assertThat(PasswordUtils.isLegacy("z".repeat(32))).isFalse();
        assertThat(PasswordUtils.isLegacy(null)).isFalse();
        assertThat(PasswordUtils.isLegacy("")).isFalse();
    }

    @Test
    @DisplayName("matches：空明文/空密文/非法密文一律 false 且不抛异常")
    void matchesHandlesNullEmptyAndMalformed() {
        String encoded = PasswordUtils.encode("Abc12345");
        assertThat(PasswordUtils.matches(null, encoded)).isFalse();
        assertThat(PasswordUtils.matches("", encoded)).isFalse();
        assertThat(PasswordUtils.matches("Abc12345", null)).isFalse();
        assertThat(PasswordUtils.matches("Abc12345", "")).isFalse();
        // 非法 BCrypt 格式：被 catch 吞掉，返回 false 而不是抛 IllegalArgumentException
        assertThat(PasswordUtils.matches("Abc12345", "not-a-valid-hash")).isFalse();
        assertThat(PasswordUtils.matches("Abc12345", "$2a$broken")).isFalse();
    }

    @Test
    @DisplayName("isStrong：8-32 位且同时包含字母和数字（含边界 8/32 与 7/33）")
    void isStrongBoundaryRules() {
        assertThat(PasswordUtils.isStrong("abc12345")).isTrue();          // 长度 8 下边界
        assertThat(PasswordUtils.isStrong("a".repeat(31) + "1")).isTrue(); // 长度 32 上边界
        assertThat(PasswordUtils.isStrong("abc1234")).isFalse();         // 长度 7
        assertThat(PasswordUtils.isStrong("a".repeat(32) + "1")).isFalse(); // 长度 33
        assertThat(PasswordUtils.isStrong("abcdefgh")).isFalse();        // 只有字母
        assertThat(PasswordUtils.isStrong("12345678")).isFalse();        // 只有数字
        assertThat(PasswordUtils.isStrong(null)).isFalse();
        assertThat(PasswordUtils.isStrong("")).isFalse();
        assertThat(PasswordUtils.isStrong("中文密码abc123")).isTrue();    // 含 ASCII 字母与数字（长度按字符计 10）
        assertThat(PasswordUtils.isStrong("中文密码123456")).isFalse();   // 仅数字 + 中文，无 ASCII 字母
    }
}
