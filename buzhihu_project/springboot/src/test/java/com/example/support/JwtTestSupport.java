package com.example.support;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.example.common.config.JwtProperties;
import com.example.entity.Account;
import com.example.entity.Admin;
import com.example.entity.User;

import java.util.Date;

/**
 * 测试用 JWT 支撑：固定测试密钥、构造合法/过期/错误签名/缺 tv 声明的 token，
 * 以及构造 USER / ADMIN 账号对象。仅用于 src/test，不进入生产代码。
 */
public final class JwtTestSupport {

    /** 长度 >= 32、不含弱口令黑名单词与历史默认值特征的测试密钥 */
    public static final String SECRET = "unit-test-only-hmac256-secret-0123456789-abcdef";
    /** 另一把密钥，用于伪造签名场景 */
    public static final String OTHER_SECRET = "another-wrong-secret-key-9876543210-zyxwvu";

    private JwtTestSupport() {
    }

    public static JwtProperties props() {
        JwtProperties props = new JwtProperties();
        props.setSecret(SECRET);
        props.setExpireHours(2);
        return props;
    }

    /** 合法签名、1 小时后过期、带 tv 声明的 token（不依赖 TokenUtils 静态状态） */
    public static String token(String audience, int tv) {
        return JWT.create()
                .withAudience(audience)
                .withClaim("tv", tv)
                .withExpiresAt(new Date(System.currentTimeMillis() + 3_600_000L))
                .sign(Algorithm.HMAC256(SECRET));
    }

    /** 合法签名，但完全不携带 tv 声明（模拟升级前签发的历史 token） */
    public static String tokenWithoutTv(String audience) {
        return JWT.create()
                .withAudience(audience)
                .withExpiresAt(new Date(System.currentTimeMillis() + 3_600_000L))
                .sign(Algorithm.HMAC256(SECRET));
    }

    /** 合法签名但已过期（过期时间 = 当前时间 - 60 秒） */
    public static String expiredToken(String audience, int tv) {
        return JWT.create()
                .withAudience(audience)
                .withClaim("tv", tv)
                .withExpiresAt(new Date(System.currentTimeMillis() - 60_000L))
                .sign(Algorithm.HMAC256(SECRET));
    }

    /** 用错误密钥签名的 token（验签必须失败） */
    public static String wrongSecretToken(String audience, int tv) {
        return JWT.create()
                .withAudience(audience)
                .withClaim("tv", tv)
                .withExpiresAt(new Date(System.currentTimeMillis() + 3_600_000L))
                .sign(Algorithm.HMAC256(OTHER_SECRET));
    }

    /** 构造普通用户账号：id/role=USER/status=0/tokenVersion */
    public static User user(int id, int tokenVersion) {
        User user = new User();
        user.setId(id);
        user.setUsername("user" + id);
        user.setRole("USER");
        user.setStatus("0");
        user.setTokenVersion(tokenVersion);
        return user;
    }

    /** 构造管理员账号：id/role=ADMIN/status=0/tokenVersion */
    public static Admin admin(int id, int tokenVersion) {
        Admin admin = new Admin();
        admin.setId(id);
        admin.setUsername("admin" + id);
        admin.setRole("ADMIN");
        admin.setStatus("0");
        admin.setTokenVersion(tokenVersion);
        return admin;
    }

    /** 仅带 id 与角色的轻量账号（用于 mock TokenUtils.getCurrentUser 的返回值） */
    public static Account principal(int id, String role) {
        Account account = new Account();
        account.setId(id);
        account.setRole(role);
        return account;
    }

    /** 空账号：模拟未登录 / token 无效时 getCurrentUser 的返回 */
    public static Account anonymous() {
        return new Account();
    }
}
