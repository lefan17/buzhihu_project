package com.example.common.config;

import com.example.entity.Account;
import com.example.entity.Admin;
import com.example.entity.User;
import com.example.exception.CustomException;
import com.example.service.AdminService;
import com.example.service.UserService;
import com.example.support.JwtTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * JwtInterceptor.preHandle 单元测试（不启动 Spring 容器，直接调用拦截器并注入 mock 依赖）。
 * 验证点：token 仅从 Header 读取；验签先于查库（伪造/错误密钥不触达任何用户查询）；
 * 缺 token/坏 token→401；封禁→5007；账号不存在→5004；tv 不一致/缺 tv→401；
 * 角色白名单与后台接口管理员权限（角色不符→403 NO_AUTH）；放行时返回 true。
 */
class JwtInterceptorTest {

    private JwtInterceptor interceptor;
    private AdminService adminService;
    private UserService userService;

    @BeforeEach
    void setUp() {
        interceptor = new JwtInterceptor();
        adminService = mock(AdminService.class);
        userService = mock(UserService.class);
        ReflectionTestUtils.setField(interceptor, "adminService", adminService);
        ReflectionTestUtils.setField(interceptor, "userService", userService);
        ReflectionTestUtils.setField(interceptor, "jwtProperties", JwtTestSupport.props());
    }

    private boolean preHandle(String token, String method, String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        if (token != null) {
            request.addHeader("token", token);
        }
        return interceptor.preHandle(request, new MockHttpServletResponse(), new Object());
    }

    private CustomException expectFailure(String token, String method, String uri) {
        return (CustomException) org.junit.jupiter.api.Assertions.assertThrows(CustomException.class,
                () -> preHandle(token, method, uri));
    }

    // ---------- 1. 认证失败路径 ----------

    @Test
    @DisplayName("无 token：抛 401 无效 token，且不查库")
    void missingTokenRejected() {
        CustomException ex = expectFailure(null, "GET", "/blog/add");

        assertThat(ex.getCode()).isEqualTo("401");
        assertThat(ex.getMsg()).isEqualTo("无效的token");
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("token 仅放在查询参数 ?token=xxx 而不在 Header：仍按无 token 拒绝（禁止查询串回退）")
    void queryParamTokenIsNotAccepted() {
        String token = JwtTestSupport.token("5-USER", 0);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/blog/add");
        request.setParameter("token", token);

        CustomException ex = (CustomException) org.junit.jupiter.api.Assertions.assertThrows(CustomException.class,
                () -> interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));

        assertThat(ex.getCode()).isEqualTo("401");
        assertThat(ex.getMsg()).isEqualTo("无效的token");
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("格式非法的 token：抛 401 校验失败，且不查库")
    void malformedTokenRejected() {
        CustomException ex = expectFailure("not.a.jwt", "GET", "/blog/add");

        assertThat(ex.getCode()).isEqualTo("401");
        assertThat(ex.getMsg()).isEqualTo("token验证失败，请重新登录");
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("错误密钥签名的 ADMIN token：验签失败抛 401，且绝不查库（防伪造提权/账号枚举）")
    void wrongSecretAdminTokenRejectedBeforeDbLookup() {
        CustomException ex = expectFailure(JwtTestSupport.wrongSecretToken("1-ADMIN", 0), "GET", "/admin/selectAll");

        assertThat(ex.getCode()).isEqualTo("401");
        assertThat(ex.getMsg()).isEqualTo("token验证失败，请重新登录");
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("过期 token：抛 401 校验失败，且不查库")
    void expiredTokenRejected() {
        CustomException ex = expectFailure(JwtTestSupport.expiredToken("5-USER", 0), "GET", "/blog/add");

        assertThat(ex.getCode()).isEqualTo("401");
        assertThat(ex.getMsg()).isEqualTo("token验证失败，请重新登录");
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("篡改 payload（USER→ADMIN）签名不匹配：抛 401 且不查库")
    void tamperedPayloadRejected() {
        String[] userParts = JwtTestSupport.token("5-USER", 0).split("\\.");
        String[] adminParts = JwtTestSupport.token("1-ADMIN", 0).split("\\.");
        String tampered = userParts[0] + "." + adminParts[1] + "." + userParts[2];

        CustomException ex = expectFailure(tampered, "GET", "/admin/selectAll");

        assertThat(ex.getCode()).isEqualTo("401");
        assertThat(ex.getMsg()).isEqualTo("token验证失败，请重新登录");
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("audience 格式非法（无 -role 分隔）：抛 401 校验失败，不查库")
    void malformedAudienceRejected() {
        CustomException ex = expectFailure(JwtTestSupport.token("garbage", 0), "GET", "/blog/add");

        assertThat(ex.getCode()).isEqualTo("401");
        assertThat(ex.getMsg()).isEqualTo("token验证失败，请重新登录");
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("角色不在白名单（ROOT）：抛 401 校验失败，不查库")
    void unknownRoleRejected() {
        CustomException ex = expectFailure(JwtTestSupport.token("1-ROOT", 0), "GET", "/admin/selectAll");

        assertThat(ex.getCode()).isEqualTo("401");
        assertThat(ex.getMsg()).isEqualTo("token验证失败，请重新登录");
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("USER token 查无此人：抛 5004 用户不存在")
    void userNotFoundRejected() {
        when(userService.selectById(5)).thenReturn(null);

        CustomException ex = expectFailure(JwtTestSupport.token("5-USER", 0), "GET", "/blog/add");

        assertThat(ex.getCode()).isEqualTo("5004");
        assertThat(ex.getMsg()).isEqualTo("用户不存在");
        verify(userService).selectById(5);
        verifyNoInteractions(adminService);
    }

    @Test
    @DisplayName("ADMIN token 查无此人：抛 5004 用户不存在，且不查 user 表")
    void adminNotFoundRejected() {
        when(adminService.selectById(1)).thenReturn(null);

        CustomException ex = expectFailure(JwtTestSupport.token("1-ADMIN", 0), "GET", "/admin/selectAll");

        assertThat(ex.getCode()).isEqualTo("5004");
        verify(adminService).selectById(1);
        verifyNoInteractions(userService);
    }

    @Test
    @DisplayName("账号已封禁（status=1）：抛 5007 账号已被封禁")
    void bannedUserRejected() {
        User banned = JwtTestSupport.user(5, 0);
        banned.setStatus("1");
        when(userService.selectById(5)).thenReturn(banned);

        CustomException ex = expectFailure(JwtTestSupport.token("5-USER", 0), "GET", "/blog/add");

        assertThat(ex.getCode()).isEqualTo("5007");
        assertThat(ex.getMsg()).isEqualTo("账号已被封禁，请联系管理员");
    }

    @Test
    @DisplayName("改密后旧 token：tv 与库中 tokenVersion 不一致抛 401")
    void tokenVersionMismatchRejected() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 2));

        CustomException ex = expectFailure(JwtTestSupport.token("5-USER", 1), "GET", "/blog/add");

        assertThat(ex.getCode()).isEqualTo("401");
        assertThat(ex.getMsg()).isEqualTo("token验证失败，请重新登录");
    }

    @Test
    @DisplayName("历史 token 缺少 tv 声明：抛 401 校验失败")
    void missingTvClaimRejected() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));

        CustomException ex = expectFailure(JwtTestSupport.tokenWithoutTv("5-USER"), "GET", "/blog/add");

        assertThat(ex.getCode()).isEqualTo("401");
        assertThat(ex.getMsg()).isEqualTo("token验证失败，请重新登录");
    }

    @Test
    @DisplayName("库中 tokenVersion 为 null 时按 0 处理：tv=0 的 token 放行")
    void nullDbTokenVersionTreatedAsZero() {
        User dbUser = JwtTestSupport.user(5, 0);
        dbUser.setTokenVersion(null);
        when(userService.selectById(5)).thenReturn(dbUser);

        assertThat(preHandle(JwtTestSupport.token("5-USER", 0), "POST", "/blog/add")).isTrue();
    }

    // ---------- 2. 角色白名单与后台接口鉴权 ----------

    @Test
    @DisplayName("合法 USER token 访问普通业务接口：放行并返回 true，只查 user 表")
    void validUserTokenPasses() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));

        assertThat(preHandle(JwtTestSupport.token("5-USER", 0), "POST", "/blog/add")).isTrue();
        verify(userService).selectById(5);
        verifyNoInteractions(adminService);
    }

    @Test
    @DisplayName("合法 ADMIN token 访问后台接口 /admin/selectAll：放行，只查 admin 表")
    void validAdminTokenPassesOnAdminApi() {
        when(adminService.selectById(1)).thenReturn(JwtTestSupport.admin(1, 0));

        assertThat(preHandle(JwtTestSupport.token("1-ADMIN", 0), "GET", "/admin/selectAll")).isTrue();
        verify(adminService).selectById(1);
        verifyNoInteractions(userService);
    }

    @Test
    @DisplayName("普通用户访问 /admin/**：抛 403 无权限操作")
    void userOnAdminApiForbidden() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));

        CustomException ex = expectFailure(JwtTestSupport.token("5-USER", 0), "GET", "/admin/selectAll");

        assertThat(ex.getCode()).isEqualTo("403");
        assertThat(ex.getMsg()).isEqualTo("无权限操作");
    }

    @Test
    @DisplayName("/user/ 模块：普通用户删除/查询全部/封禁等被拒 403，仅 /user/update 与 /user/selectById 放行")
    void userModuleAdminRules() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));
        String token = JwtTestSupport.token("5-USER", 0);

        assertThat(expectFailure(token, "DELETE", "/user/delete/1").getCode()).isEqualTo("403");
        assertThat(expectFailure(token, "GET", "/user/selectAll").getCode()).isEqualTo("403");
        assertThat(expectFailure(token, "GET", "/user/selectPage").getCode()).isEqualTo("403");
        assertThat(expectFailure(token, "PUT", "/user/ban/9").getCode()).isEqualTo("403");
        assertThat(expectFailure(token, "POST", "/user/add").getCode()).isEqualTo("403");

        assertThat(preHandle(token, "PUT", "/user/update")).isTrue();
        assertThat(preHandle(token, "GET", "/user/selectById/5")).isTrue();
    }

    @Test
    @DisplayName("/category/ 与 /notice/：写操作普通用户被拒 403，select* 只读放行")
    void categoryAndNoticeWriteRules() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));
        String token = JwtTestSupport.token("5-USER", 0);

        assertThat(expectFailure(token, "POST", "/category/add").getCode()).isEqualTo("403");
        assertThat(expectFailure(token, "DELETE", "/category/delete/1").getCode()).isEqualTo("403");
        assertThat(expectFailure(token, "POST", "/notice/add").getCode()).isEqualTo("403");
        assertThat(expectFailure(token, "PUT", "/notice/update").getCode()).isEqualTo("403");

        assertThat(preHandle(token, "GET", "/category/selectAll")).isTrue();
        assertThat(preHandle(token, "GET", "/notice/selectAll")).isTrue();
    }

    @Test
    @DisplayName("/activity/：普通用户写操作被拒 403，select*/updateReadCount 放行")
    void activityWriteRules() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));
        String token = JwtTestSupport.token("5-USER", 0);

        assertThat(expectFailure(token, "POST", "/activity/add").getCode()).isEqualTo("403");
        assertThat(expectFailure(token, "DELETE", "/activity/delete/1").getCode()).isEqualTo("403");
        assertThat(expectFailure(token, "PUT", "/activity/update").getCode()).isEqualTo("403");

        assertThat(preHandle(token, "GET", "/activity/selectPage")).isTrue();
        assertThat(preHandle(token, "PUT", "/activity/updateReadCount/1")).isTrue();
    }

    @Test
    @DisplayName("/activitySign/selectPage 仅管理员：普通用户 403，管理员放行；普通报名 /activitySign/add 放行")
    void activitySignRules() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));
        when(adminService.selectById(1)).thenReturn(JwtTestSupport.admin(1, 0));

        assertThat(expectFailure(JwtTestSupport.token("5-USER", 0), "GET", "/activitySign/selectPage").getCode())
                .isEqualTo("403");
        assertThat(preHandle(JwtTestSupport.token("1-ADMIN", 0), "GET", "/activitySign/selectPage")).isTrue();
        assertThat(preHandle(JwtTestSupport.token("5-USER", 0), "POST", "/activitySign/add")).isTrue();
    }

    @Test
    @DisplayName("/report/：handle/selectPage 需管理员（普通用户 403），add/myReports 放行")
    void reportRules() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));
        String token = JwtTestSupport.token("5-USER", 0);

        assertThat(expectFailure(token, "POST", "/report/handle").getCode()).isEqualTo("403");
        assertThat(expectFailure(token, "GET", "/report/selectPage").getCode()).isEqualTo("403");
        assertThat(preHandle(token, "POST", "/report/add")).isTrue();
        assertThat(preHandle(token, "GET", "/report/myReports")).isTrue();
    }

    @Test
    @DisplayName("/dashboard/** 仅管理员：普通用户 403，管理员放行")
    void dashboardAdminOnly() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));
        when(adminService.selectById(1)).thenReturn(JwtTestSupport.admin(1, 0));

        assertThat(expectFailure(JwtTestSupport.token("5-USER", 0), "GET", "/dashboard/stats").getCode())
                .isEqualTo("403");
        assertThat(preHandle(JwtTestSupport.token("1-ADMIN", 0), "GET", "/dashboard/stats")).isTrue();
    }

    @Test
    @DisplayName("/comment/：selectPage/selectAll/update 需管理员（普通用户 403），add/delete/selectById 放行")
    void commentRules() {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));
        String token = JwtTestSupport.token("5-USER", 0);

        assertThat(expectFailure(token, "PUT", "/comment/update").getCode()).isEqualTo("403");
        assertThat(expectFailure(token, "GET", "/comment/selectAll").getCode()).isEqualTo("403");
        assertThat(expectFailure(token, "GET", "/comment/selectPage").getCode()).isEqualTo("403");

        assertThat(preHandle(token, "POST", "/comment/add")).isTrue();
        assertThat(preHandle(token, "DELETE", "/comment/delete/1")).isTrue();
        assertThat(preHandle(token, "GET", "/comment/selectById/1")).isTrue();
    }

    @Test
    @DisplayName("每次请求只查询一次账号表：合法 token 命中正确分支，另一分支零调用")
    void queriesExactlyOneAccountTable() {
        when(adminService.selectById(1)).thenReturn(JwtTestSupport.admin(1, 0));

        assertThat(preHandle(JwtTestSupport.token("1-ADMIN", 0), "GET", "/dashboard/stats")).isTrue();

        verify(adminService, times(1)).selectById(1);
        verify(userService, never()).selectById(org.mockito.ArgumentMatchers.any());
    }
}
