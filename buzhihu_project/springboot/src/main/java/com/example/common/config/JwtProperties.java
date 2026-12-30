package com.example.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.util.Arrays;
import java.util.List;

/**
 * JWT 配置：签名密钥与 token 有效期（小时）。
 * 安全要求：密钥必须由部署环境通过环境变量 JWT_SECRET 注入，代码中不再内置任何默认值；
 * 启动阶段强校验（非空、长度≥32、非弱口令 / 不含历史默认标记），不满足则拒绝启动（fail-fast）。
 */
@Component
@ConfigurationProperties(prefix = "jwt")
public class JwtProperties {

    /** HMAC256 签名密钥（必须由环境变量 JWT_SECRET 注入，无默认值） */
    private String secret;

    /** token 有效期（小时） */
    private int expireHours = 2;

    /** 弱口令黑名单（不区分大小写，精确匹配） */
    private static final List<String> WEAK_SECRETS = Arrays.asList(
            "secret", "jwt-secret", "jwtsecret", "password", "123456", "changeme",
            "default", "buzhihu", "buzhihu-secret", "please-change", "please_change",
            "test", "admin", "root", "12345678901234567890123456789012");

    @PostConstruct
    public void validate() {
        if (secret == null || secret.trim().isEmpty()) {
            throw new IllegalStateException(
                    "[JWT] 未配置 jwt.secret：请通过环境变量 JWT_SECRET 注入至少 32 位的随机密钥后再启动");
        }
        String s = secret.trim();
        if (s.length() < 32) {
            throw new IllegalStateException(
                    "[JWT] jwt.secret 长度不足 32 位，存在被暴力破解风险，请更换为至少 32 位的随机密钥");
        }
        String lower = s.toLowerCase();
        for (String weak : WEAK_SECRETS) {
            if (lower.equals(weak)) {
                throw new IllegalStateException("[JWT] jwt.secret 命中了弱口令黑名单，请更换为强随机密钥");
            }
        }
        // 拒绝历史默认值的特征标记，避免沿用旧内置默认密钥
        if (lower.contains("please-change") || lower.contains("please_change") || lower.contains("buzhihu")) {
            throw new IllegalStateException("[JWT] jwt.secret 疑似沿用历史默认密钥，请更换为强随机密钥");
        }
    }

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public int getExpireHours() {
        return expireHours;
    }

    public void setExpireHours(int expireHours) {
        this.expireHours = expireHours;
    }
}
