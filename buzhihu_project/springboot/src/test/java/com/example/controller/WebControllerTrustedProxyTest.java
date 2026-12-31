package com.example.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WebController 可信代理规则判定单元测试：精确 IP、IPv4 CIDR、非法条目容错、IPv6 与边界。
 */
class WebControllerTrustedProxyTest {

    @Test
    @DisplayName("空或 null 的配置/地址一律不信任")
    void blankRulesNeverTrust() {
        assertThat(WebController.isTrustedProxy("127.0.0.1", null)).isFalse();
        assertThat(WebController.isTrustedProxy("127.0.0.1", "   ")).isFalse();
        assertThat(WebController.isTrustedProxy(null, "127.0.0.1")).isFalse();
        assertThat(WebController.isTrustedProxy(null, "127.0.0.0/8")).isFalse();
    }

    @Test
    @DisplayName("精确 IP 命中与未命中")
    void exactIpMatching() {
        assertThat(WebController.isTrustedProxy("127.0.0.1", "10.0.0.1, 127.0.0.1")).isTrue();
        assertThat(WebController.isTrustedProxy("127.0.0.2", "10.0.0.1, 127.0.0.1")).isFalse();
    }

    @Test
    @DisplayName("IPv4 CIDR：网段内命中（含首尾地址），网段外不命中")
    void cidrMatching() {
        String rules = " 172.31.0.0/24 , 192.168.10.0/28 ";
        assertThat(WebController.isTrustedProxy("172.31.0.1", rules)).isTrue();
        assertThat(WebController.isTrustedProxy("172.31.0.254", rules)).isTrue();
        assertThat(WebController.isTrustedProxy("172.31.1.1", rules)).isFalse();
        assertThat(WebController.isTrustedProxy("172.30.255.255", rules)).isFalse();
        assertThat(WebController.isTrustedProxy("192.168.10.15", rules)).isTrue();
        assertThat(WebController.isTrustedProxy("192.168.10.16", rules)).isFalse();
    }

    @Test
    @DisplayName("非法 CIDR 条目被忽略，不影响同配置中其他有效条目")
    void invalidCidrEntryIgnored() {
        String rules = "not-an-ip/99, 172.31.0.0/24";
        assertThat(WebController.isTrustedProxy("172.31.0.9", rules)).isTrue();
        assertThat(WebController.isTrustedProxy("203.0.113.9", rules)).isFalse();
        assertThat(WebController.isTrustedProxy("172.31.0.9", "bad/")).isFalse();
    }

    @Test
    @DisplayName("IPv6 仅支持精确匹配；IPv6 地址对比 IPv4 CIDR 规则不抛异常且不命中")
    void ipv6ExactOnly() {
        assertThat(WebController.isTrustedProxy("::1", "::1")).isTrue();
        assertThat(WebController.isTrustedProxy("::1", "172.31.0.0/24")).isFalse();
        assertThat(WebController.isTrustedProxy("2001:db8::1", "::1, 172.31.0.0/24")).isFalse();
    }
}
