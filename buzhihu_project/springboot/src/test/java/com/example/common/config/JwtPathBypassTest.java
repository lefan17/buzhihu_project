package com.example.common.config;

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
import static org.mockito.Mockito.when;

/**
 * P0-1 回归测试：分号矩阵参数（;x）等可疑路径不得绕过管理员接口鉴权。
 */
class JwtPathBypassTest {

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
        when(userService.selectById(5)).thenReturn((User) JwtTestSupport.user(5, 0));
        when(adminService.selectById(1)).thenReturn((Admin) JwtTestSupport.admin(1, 0));
    }

    private CustomException expectFailure(String token, String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.addHeader("token", token);
        return (CustomException) org.junit.jupiter.api.Assertions.assertThrows(CustomException.class,
                () -> interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));
    }

    @Test
    @DisplayName("P0-1：普通用户 token 访问 /admin;x/selectPage 等带分号路径一律 403，不再进入管理员接口")
    void matrixParamBypassRejectedForUserToken() {
        String token = JwtTestSupport.token("5-USER", 0);
        String[] uris = {
                "/admin;x/selectPage",
                "/admin;foo=bar/delete/1",
                "/user;x/selectPage",
                "/dashboard;x/statistics",
                "/report;x/selectPage",
                "/comment;x/selectPage",
                "/activitySign;x/selectPage",
                "/admin/%3bx/selectPage",
                "/admin%3bx/selectPage"
        };
        for (String uri : uris) {
            CustomException ex = expectFailure(token, uri);
            assertThat(ex.getCode()).as(uri).isEqualTo("403");
            assertThat(ex.getMsg()).as(uri).isEqualTo("无权限操作");
        }
    }

    @Test
    @DisplayName("P0-1：管理员 token 走可疑路径同样被拒绝（统一拒绝，不依赖角色）")
    void adminTokenAlsoRejectedOnSuspiciousPath() {
        CustomException ex = expectFailure(JwtTestSupport.token("1-ADMIN", 0), "/admin;x/selectPage");
        assertThat(ex.getCode()).isEqualTo("403");
    }

    @Test
    @DisplayName("P0-1：重复斜杠归一化后仍按管理员接口校验（USER → 403）")
    void duplicateSlashPathStillRequiresAdmin() {
        CustomException ex = expectFailure(JwtTestSupport.token("5-USER", 0), "/admin//selectPage");
        assertThat(ex.getCode()).isEqualTo("403");
    }

    @Test
    @DisplayName("normalizedPath：去掉 contextPath、拒绝矩阵参数/反斜杠、解码后再判断")
    void normalizedPathHandlesContextAndMatrixParams() {
        MockHttpServletRequest bad = new MockHttpServletRequest("GET", "/api/admin;x/selectPage");
        bad.setContextPath("/api");
        assertThat(JwtInterceptor.normalizedPath(bad)).isNull();

        MockHttpServletRequest backslash = new MockHttpServletRequest("GET", "/admin\\selectPage");
        assertThat(JwtInterceptor.normalizedPath(backslash)).isNull();

        MockHttpServletRequest ok = new MockHttpServletRequest("GET", "/api/admin/selectPage");
        ok.setContextPath("/api");
        assertThat(JwtInterceptor.normalizedPath(ok)).isEqualTo("/admin/selectPage");
    }

    @Test
    @DisplayName("正常路径不受影响：普通用户可访问 /blog/add 与 /user/update，管理员接口仍 403")
    void normalPathsBehaveAsBefore() {
        String userToken = JwtTestSupport.token("5-USER", 0);

        MockHttpServletRequest blogAdd = new MockHttpServletRequest("POST", "/blog/add");
        blogAdd.addHeader("token", userToken);
        assertThat(interceptor.preHandle(blogAdd, new MockHttpServletResponse(), new Object())).isTrue();

        MockHttpServletRequest userUpdate = new MockHttpServletRequest("PUT", "/user/update");
        userUpdate.addHeader("token", userToken);
        assertThat(interceptor.preHandle(userUpdate, new MockHttpServletResponse(), new Object())).isTrue();

        CustomException adminEx = expectFailure(userToken, "/admin/selectPage");
        assertThat(adminEx.getCode()).isEqualTo("403");
    }

    @Test
    @DisplayName("SuspiciousPathFilter：分号/编码分号/双斜杠/反斜杠路径直接返回 403 JSON，不进入后续过滤链；正常路径放行")
    void filterRejectsSuspiciousPaths() throws Exception {
        SuspiciousPathFilter filter = new SuspiciousPathFilter();
        String[] badUris = {"/admin;x/selectPage", "/admin/%3bx/selectPage", "/admin//selectPage", "/admin\\selectPage"};
        for (String uri : badUris) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
            MockHttpServletResponse response = new MockHttpServletResponse();
            org.springframework.mock.web.MockFilterChain chain = new org.springframework.mock.web.MockFilterChain();
            filter.doFilter(request, response, chain);
            assertThat(response.getContentAsString()).as(uri).contains("\"code\":\"403\"");
            assertThat(chain.getRequest()).as(uri).isNull();
        }
        MockHttpServletRequest ok = new MockHttpServletRequest("GET", "/admin/selectPage");
        MockHttpServletResponse okResponse = new MockHttpServletResponse();
        org.springframework.mock.web.MockFilterChain okChain = new org.springframework.mock.web.MockFilterChain();
        filter.doFilter(ok, okResponse, okChain);
        assertThat(okChain.getRequest()).isNotNull();
    }
}
