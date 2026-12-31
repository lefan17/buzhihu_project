package com.example.utils;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.example.common.config.JwtProperties;
import com.example.entity.Account;
import com.example.entity.Admin;
import com.example.entity.User;
import com.example.service.AdminService;
import com.example.service.UserService;
import com.example.support.JwtTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * TokenUtils 单元测试。
 * 验证点：签发 token 的 audience（userId-role）、tv（token_version）声明与有效期；
 * 解析时的验签（篡改/过期/错误密钥）、按角色查库、封禁版本 mismatch/缺 tv 声明拒绝、异常兜底返回空账号。
 */
class TokenUtilsTest {

    private AdminService adminService;
    private UserService userService;

    @BeforeEach
    void setUp() {
        adminService = mock(AdminService.class);
        userService = mock(UserService.class);
        JwtProperties props = JwtTestSupport.props();
        // TokenUtils 通过 @PostConstruct 把实例依赖写入静态字段，这里手工模拟容器注入
        TokenUtils tokenUtils = new TokenUtils();
        ReflectionTestUtils.setField(tokenUtils, "adminService", adminService);
        ReflectionTestUtils.setField(tokenUtils, "userService", userService);
        ReflectionTestUtils.setField(tokenUtils, "jwtProperties", props);
        tokenUtils.setUserService();
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        ReflectionTestUtils.setField(TokenUtils.class, "staticAdminService", null);
        ReflectionTestUtils.setField(TokenUtils.class, "staticUserService", null);
        ReflectionTestUtils.setField(TokenUtils.class, "staticJwtProperties", null);
    }

    private void withRequest(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (token != null) {
            request.addHeader("token", token);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @Test
    @DisplayName("createToken：audience 写入 userId-role，tv 声明写入 tokenVersion，签名与有效期符合配置")
    void createTokenCarriesAudienceTvAndExpiry() {
        long before = System.currentTimeMillis();
        String token = TokenUtils.createToken("5-USER", 3);
        long after = System.currentTimeMillis();

        // 用同一密钥验签成功
        JWTVerifier verifier = JWT.require(Algorithm.HMAC256(JwtTestSupport.SECRET)).build();
        DecodedJWT jwt = verifier.verify(token);
        assertThat(jwt.getAudience()).containsExactly("5-USER");
        assertThat(jwt.getClaim("tv").asInt()).isEqualTo(3);
        // expireHours=2：过期时间应在 [before+2h, after+2h] 区间内（允许秒级截断误差 1s）
        Date expiresAt = jwt.getExpiresAt();
        assertThat(expiresAt.getTime()).isBetween(before + 7_200_000L - 1000L, after + 7_200_000L + 1000L);
    }

    @Test
    @DisplayName("createToken：tokenVersion 为 null 时 tv 默认写入 0")
    void createTokenNullVersionDefaultsToZero() {
        String token = TokenUtils.createToken("5-USER", null);

        DecodedJWT jwt = JWT.decode(token);
        assertThat(jwt.getClaim("tv").asInt()).isEqualTo(0);
        assertThat(jwt.getAudience()).containsExactly("5-USER");
    }

    @Test
    @DisplayName("getCurrentUser：USER 角色 token 验签通过后调用 userService.selectById 并返回该用户")
    void getCurrentUserUserRole() {
        User dbUser = JwtTestSupport.user(5, 3);
        when(userService.selectById(5)).thenReturn(dbUser);
        withRequest(JwtTestSupport.token("5-USER", 3));

        Account current = TokenUtils.getCurrentUser();

        assertThat(current).isSameAs(dbUser);
        verify(userService).selectById(5);
        verifyNoInteractions(adminService);
    }

    @Test
    @DisplayName("getCurrentUser：ADMIN 角色 token 验签通过后调用 adminService.selectById 并返回管理员")
    void getCurrentUserAdminRole() {
        Admin dbAdmin = JwtTestSupport.admin(2, 0);
        when(adminService.selectById(2)).thenReturn(dbAdmin);
        withRequest(JwtTestSupport.token("2-ADMIN", 0));

        Account current = TokenUtils.getCurrentUser();

        assertThat(current).isSameAs(dbAdmin);
        verify(adminService).selectById(2);
        verifyNoInteractions(userService);
    }

    @Test
    @DisplayName("getCurrentUser：请求头无 token 时返回空账号（id=null）且不查库")
    void getCurrentUserNoTokenReturnsEmpty() {
        withRequest(null);

        Account current = TokenUtils.getCurrentUser();

        assertThat(current).isNotNull();
        assertThat(current.getId()).isNull();
        verifyNoInteractions(userService, adminService);
    }

    @Test
    @DisplayName("getCurrentUser：篡改 payload（把 USER token 改成 ADMIN）因签名不匹配被拒绝，不查库")
    void getCurrentUserTamperedPayloadRejected() {
        String[] userParts = JwtTestSupport.token("5-USER", 0).split("\\.");
        String[] adminParts = JwtTestSupport.token("1-ADMIN", 0).split("\\.");
        String tampered = userParts[0] + "." + adminParts[1] + "." + userParts[2];
        withRequest(tampered);

        Account current = TokenUtils.getCurrentUser();

        assertThat(current.getId()).isNull();
        verifyNoInteractions(userService, adminService);
    }

    @Test
    @DisplayName("getCurrentUser：错误密钥签名的 token 验签失败，不查库")
    void getCurrentUserWrongSecretRejected() {
        withRequest(JwtTestSupport.wrongSecretToken("1-ADMIN", 0));

        Account current = TokenUtils.getCurrentUser();

        assertThat(current.getId()).isNull();
        verifyNoInteractions(userService, adminService);
    }

    @Test
    @DisplayName("getCurrentUser：过期 token 被拒绝，不查库")
    void getCurrentUserExpiredTokenRejected() {
        withRequest(JwtTestSupport.expiredToken("5-USER", 0));

        Account current = TokenUtils.getCurrentUser();

        assertThat(current.getId()).isNull();
        verifyNoInteractions(userService, adminService);
    }

    @Test
    @DisplayName("getCurrentUser：token_version 与库中不一致（改密后旧 token）返回空账号")
    void getCurrentUserTokenVersionMismatchRejected() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 1));
        withRequest(JwtTestSupport.token("5-USER", 0)); // token tv=0，库中已递增到 1

        Account current = TokenUtils.getCurrentUser();

        assertThat(current.getId()).isNull();
        verify(userService).selectById(5);
    }

    @Test
    @DisplayName("getCurrentUser：历史 token 缺少 tv 声明时同样拒绝")
    void getCurrentUserMissingTvClaimRejected() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));
        withRequest(JwtTestSupport.tokenWithoutTv("5-USER"));

        Account current = TokenUtils.getCurrentUser();

        assertThat(current.getId()).isNull();
        verify(userService).selectById(5);
    }

    @Test
    @DisplayName("getCurrentUser：token 合法但用户已不存在时返回空账号")
    void getCurrentUserUserNotFoundReturnsEmpty() {
        when(userService.selectById(5)).thenReturn(null);
        withRequest(JwtTestSupport.token("5-USER", 0));

        Account current = TokenUtils.getCurrentUser();

        assertThat(current.getId()).isNull();
        verify(userService).selectById(5);
    }

    @Test
    @DisplayName("getCurrentUser：角色不在白名单（如 ROOT）返回空账号且不查库")
    void getCurrentUserUnknownRoleRejected() {
        withRequest(JwtTestSupport.token("5-ROOT", 0));

        Account current = TokenUtils.getCurrentUser();

        assertThat(current.getId()).isNull();
        verifyNoInteractions(userService, adminService);
    }

    @Test
    @DisplayName("getCurrentUser：无请求上下文（非 Web 线程）时兜底返回空账号而不抛异常")
    void getCurrentUserWithoutRequestContextReturnsEmpty() {
        RequestContextHolder.resetRequestAttributes();

        Account current = TokenUtils.getCurrentUser();

        assertThat(current).isNotNull();
        assertThat(current.getId()).isNull();
    }

    @Test
    @DisplayName("getCurrentUser：库中 tokenVersion 为 null 时按 0 处理，tv=0 的 token 可通过")
    void getCurrentUserNullDbVersionTreatedAsZero() {
        User dbUser = JwtTestSupport.user(5, 0);
        dbUser.setTokenVersion(null);
        when(userService.selectById(5)).thenReturn(dbUser);
        withRequest(JwtTestSupport.token("5-USER", 0));

        Account current = TokenUtils.getCurrentUser();

        assertThat(current).isSameAs(dbUser);
        verify(userService).selectById(5);
    }
}
