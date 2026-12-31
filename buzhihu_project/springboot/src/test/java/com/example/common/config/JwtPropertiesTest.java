package com.example.common.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JwtProperties 启动强校验测试。
 * 验证点：密钥非空、长度 >= 32、弱口令黑名单/历史默认值特征拒绝；合法强密钥通过；默认有效期 2 小时。
 */
class JwtPropertiesTest {

    @Test
    @DisplayName("默认 expireHours=2，强随机密钥（>=32 位）校验通过")
    void strongSecretPassesAndDefaultExpireIsTwoHours() {
        JwtProperties props = new JwtProperties();
        props.setSecret("k9Qm2Zr7Lx4Tv8Np1Wc6Yh3Bd5Fs0Jg2"); // 32 位随机串

        assertThat(props.getExpireHours()).isEqualTo(2);
        assertThatCode(props::validate).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("secret 为 null 时启动校验失败（fail-fast）")
    void nullSecretRejected() {
        JwtProperties props = new JwtProperties();
        assertThatThrownBy(props::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("未配置 jwt.secret");
    }

    @Test
    @DisplayName("secret 为空串/空白串时启动校验失败")
    void blankSecretRejected() {
        JwtProperties blank = new JwtProperties();
        blank.setSecret("   ");
        assertThatThrownBy(blank::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("未配置 jwt.secret");
    }

    @Test
    @DisplayName("secret 长度不足 32 位被拒绝（31 位拒绝、32 位通过）")
    void shortSecretRejected() {
        JwtProperties shortProps = new JwtProperties();
        shortProps.setSecret("k9Qm2Zr7Lx4Tv8Np1Wc6Yh3Bd5Fs0Jg"); // 31 位
        assertThatThrownBy(shortProps::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("长度不足 32 位");

        JwtProperties exact = new JwtProperties();
        exact.setSecret("k9Qm2Zr7Lx4Tv8Np1Wc6Yh3Bd5Fs0Jg2"); // 32 位
        assertThatCode(exact::validate).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("secret 命中弱口令黑名单（32 位纯数字弱口令）被拒绝")
    void weakSecretBlacklistRejected() {
        JwtProperties props = new JwtProperties();
        props.setSecret("12345678901234567890123456789012");
        assertThatThrownBy(props::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("弱口令");
    }

    @Test
    @DisplayName("secret 含历史默认值特征（buzhihu / please-change）被拒绝")
    void legacyDefaultMarkerRejected() {
        JwtProperties withBuzhihu = new JwtProperties();
        withBuzhihu.setSecret("buzhihu-0123456789012345678901234567");
        assertThatThrownBy(withBuzhihu::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("历史默认密钥");

        JwtProperties withPleaseChange = new JwtProperties();
        withPleaseChange.setSecret("please-change-0123456789012345678901");
        assertThatThrownBy(withPleaseChange::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("历史默认密钥");
    }

    @Test
    @DisplayName("secret 前后有空白时按 trim 后长度判定（带空白的短密钥仍被拒绝）")
    void secretIsTrimmedBeforeLengthCheck() {
        JwtProperties props = new JwtProperties();
        props.setSecret("   short-secret-key-1234567890   "); // trim 后 25 位
        assertThatThrownBy(props::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("长度不足 32 位");
    }
}
