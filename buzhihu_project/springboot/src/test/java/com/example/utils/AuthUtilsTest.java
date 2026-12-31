package com.example.utils;

import com.example.common.config.JwtProperties;
import com.example.entity.Account;
import com.example.entity.Admin;
import com.example.entity.User;
import com.example.exception.CustomException;
import com.example.service.AdminService;
import com.example.service.UserService;
import com.example.support.JwtTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * AuthUtils 单元测试（/files/** 等未走全局拦截器路径的自行鉴权）。
 * 验证点：缺上下文/缺 token→401 无效 token；验签失败/过期/角色非法/tv 不一致→401 校验失败；
 * 查无此人→5004；封禁→5007；合法 USER/ADMIN token 返回对应账号。
 */
class AuthUtilsTest {

    private AuthUtils authUtils;
    private AdminService adminService;
    private UserService userService;

    @BeforeEach
    void setUp() {
        authUtils = new AuthUtils();
        adminService = mock(AdminService.class);
        userService = mock(UserService.class);
        JwtProperties props = JwtTestSupport.props();
        ReflectionTestUtils.setField(authUtils, "jwtProperties", props);
        ReflectionTestUtils.setField(authUtils, "adminService", adminService);
        ReflectionTestUtils.setField(authUtils, "userService", userService);
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    private void withRequest(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (token != null) {
            request.addHeader("token", token);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private void assertCode(Runnable action, String code, String msgPart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(CustomException.class)
                .satisfies(e -> {
                    CustomException ce = (CustomException) e;
                    assertThat(ce.getCode()).isEqualTo(code);
                    assertThat(ce.getMsg()).contains(msgPart);
                });
    }

    @Test
    @DisplayName("current：无请求上下文时抛 401 无效 token")
    void noRequestContextThrowsTokenInvalid() {
        assertCode(() -> authUtils.current(), "401", "无效的token");
    }

    @Test
    @DisplayName("current：请求头缺少 token 时抛 401 无效 token，且不查库")
    void missingTokenThrowsTokenInvalid() {
        withRequest(null);

        assertCode(() -> authUtils.current(), "401", "无效的token");
        verifyNoInteractions(userService, adminService);
    }

    @Test
    @DisplayName("current：错误密钥签名的 token 抛 401 token 校验失败，且不查库")
    void wrongSignatureThrowsTokenCheckError() {
        withRequest(JwtTestSupport.wrongSecretToken("5-USER", 0));

        assertCode(() -> authUtils.current(), "401", "token验证失败");
        verifyNoInteractions(userService, adminService);
    }

    @Test
    @DisplayName("current：过期 token 抛 401 token 校验失败，且不查库")
    void expiredTokenThrowsTokenCheckError() {
        withRequest(JwtTestSupport.expiredToken("5-USER", 0));

        assertCode(() -> authUtils.current(), "401", "token验证失败");
        verifyNoInteractions(userService, adminService);
    }

    @Test
    @DisplayName("current：合法 USER token（tv 一致）返回 userService 查到的用户")
    void validUserTokenReturnsUser() {
        User dbUser = JwtTestSupport.user(5, 2);
        when(userService.selectById(5)).thenReturn(dbUser);
        withRequest(JwtTestSupport.token("5-USER", 2));

        Account current = authUtils.current();

        assertThat(current).isSameAs(dbUser);
        verify(userService).selectById(5);
        verifyNoInteractions(adminService);
    }

    @Test
    @DisplayName("current：合法 ADMIN token（tv 一致）返回 adminService 查到的管理员")
    void validAdminTokenReturnsAdmin() {
        Admin dbAdmin = JwtTestSupport.admin(1, 1);
        when(adminService.selectById(1)).thenReturn(dbAdmin);
        withRequest(JwtTestSupport.token("1-ADMIN", 1));

        Account current = authUtils.current();

        assertThat(current).isSameAs(dbAdmin);
        verify(adminService).selectById(1);
        verifyNoInteractions(userService);
    }

    @Test
    @DisplayName("current：token_version 与库中不一致（改密后旧 token）抛 401")
    void tokenVersionMismatchThrowsTokenCheckError() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 4));
        withRequest(JwtTestSupport.token("5-USER", 3));

        assertCode(() -> authUtils.current(), "401", "token验证失败");
        verify(userService).selectById(5);
    }

    @Test
    @DisplayName("current：历史 token 缺少 tv 声明抛 401")
    void missingTvClaimThrowsTokenCheckError() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));
        withRequest(JwtTestSupport.tokenWithoutTv("5-USER"));

        assertCode(() -> authUtils.current(), "401", "token验证失败");
    }

    @Test
    @DisplayName("current：token 合法但账号不存在抛 5004 用户不存在")
    void accountNotFoundThrowsUserNotExist() {
        when(userService.selectById(5)).thenReturn(null);
        withRequest(JwtTestSupport.token("5-USER", 0));

        assertCode(() -> authUtils.current(), "5004", "用户不存在");
    }

    @Test
    @DisplayName("current：账号已封禁（status=1）抛 5007 账号已被封禁")
    void bannedAccountThrowsUserBanned() {
        User banned = JwtTestSupport.user(5, 0);
        banned.setStatus("1");
        when(userService.selectById(5)).thenReturn(banned);
        withRequest(JwtTestSupport.token("5-USER", 0));

        assertCode(() -> authUtils.current(), "5007", "账号已被封禁");
    }

    @Test
    @DisplayName("current：角色不在白名单（ROOT）抛 401 校验失败且不查库")
    void unknownRoleThrowsTokenCheckError() {
        withRequest(JwtTestSupport.token("5-ROOT", 0));

        assertCode(() -> authUtils.current(), "401", "token验证失败");
        verifyNoInteractions(userService, adminService);
    }

    @Test
    @DisplayName("current：audience 格式非法（缺少 -role）抛 401 校验失败且不查库")
    void malformedAudienceThrowsTokenCheckError() {
        withRequest(JwtTestSupport.token("not-a-valid-audience", 0));

        assertCode(() -> authUtils.current(), "401", "token验证失败");
        verifyNoInteractions(userService, adminService);
    }
}
