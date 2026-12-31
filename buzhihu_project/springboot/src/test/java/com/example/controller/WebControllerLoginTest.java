package com.example.controller;

import com.example.common.enums.ResultCodeEnum;
import com.example.dto.RegisterDTO;
import com.example.entity.Account;
import com.example.entity.User;
import com.example.exception.CustomException;
import com.example.exception.GlobalExceptionHandler;
import com.example.service.AdminService;
import com.example.service.LoginAttemptService;
import com.example.service.UserService;
import com.example.support.JwtTestSupport;
import com.example.utils.TokenUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebController 登录/注册/改密入口切片测试（MockMvc standalone + 真实 GlobalExceptionHandler）。
 * 验证点：登录缺参→4001、非法角色→400、限流锁定→429；按 role 分派 USER/ADMIN 登录；
 * 登录失败调用 onFailure、成功调用 onSuccess；默认不信任 X-Forwarded-For（防伪造 IP 绕限流），
 * 仅 trusted-proxies 命中时才解析 XFF/X-Real-IP；改密角色只信当前认证上下文而不信请求体 role。
 */
class WebControllerLoginTest {

    private WebController controller;
    private AdminService adminService;
    private UserService userService;
    private LoginAttemptService loginAttemptService;
    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        adminService = mock(AdminService.class);
        userService = mock(UserService.class);
        loginAttemptService = mock(LoginAttemptService.class);
        controller = new WebController();
        ReflectionTestUtils.setField(controller, "adminService", adminService);
        ReflectionTestUtils.setField(controller, "userService", userService);
        ReflectionTestUtils.setField(controller, "loginAttemptService", loginAttemptService);
        ReflectionTestUtils.setField(controller, "trustedProxies", "");
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private ResultActions postLogin(Map<String, Object> body) throws Exception {
        return mockMvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk());
    }

    private Map<String, Object> creds(String username, String password, String role) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("username", username);
        m.put("password", password);
        m.put("role", role);
        return m;
    }

    private Account loggedUser(String username, String role, int id) {
        Account a = new Account();
        a.setId(id);
        a.setUsername(username);
        a.setRole(role);
        a.setToken("signed-token");
        return a;
    }

    // ---------- 登录 ----------

    @Test
    @DisplayName("login：缺少 username/password/role 任一字段返回 4001 参数缺失，不触达限流与账号服务")
    void loginMissingFieldsReturns4001() throws Exception {
        postLogin(creds(null, "Abc12345", "USER"))
                .andExpect(jsonPath("$.code").value("4001"))
                .andExpect(jsonPath("$.msg").value("参数缺失"));
        postLogin(creds("alice", "", "USER"))
                .andExpect(jsonPath("$.code").value("4001"));
        postLogin(creds("alice", "Abc12345", null))
                .andExpect(jsonPath("$.code").value("4001"));
        verifyNoInteractions(loginAttemptService, userService, adminService);
    }

    @Test
    @DisplayName("login：role 既非 USER 也非 ADMIN 返回 400 参数异常，不触达服务")
    void loginInvalidRoleReturns400() throws Exception {
        postLogin(creds("alice", "Abc12345", "SUPER"))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("参数异常"));
        verifyNoInteractions(loginAttemptService, userService, adminService);
    }

    @Test
    @DisplayName("login：处于锁定期时返回 429 与剩余秒数，不调用登录服务")
    void loginWhenBlockedReturns429() throws Exception {
        when(loginAttemptService.isBlocked("alice", "127.0.0.1")).thenReturn(true);
        when(loginAttemptService.remainingLockSeconds("alice", "127.0.0.1")).thenReturn(600L);

        postLogin(creds("alice", "Abc12345", "USER"))
                .andExpect(jsonPath("$.code").value("429"))
                .andExpect(jsonPath("$.msg").value("登录失败次数过多，请 600 秒后再试"));
        verifyNoInteractions(userService, adminService);
        verify(loginAttemptService, never()).onSuccess(anyString(), anyString());
    }

    @Test
    @DisplayName("login：USER 成功后返回 data.token，调用 onSuccess(username, remoteAddr)，不调用 adminService")
    void userLoginSuccess() throws Exception {
        when(userService.login(any(Account.class))).thenReturn((Account) loggedUser("alice", "USER", 5));

        postLogin(creds("alice", "Abc12345", "USER"))
                .andExpect(jsonPath("$.code").value("200"))
                .andExpect(jsonPath("$.data.token").value("signed-token"))
                .andExpect(jsonPath("$.data.role").value("USER"))
                .andExpect(jsonPath("$.data.password").doesNotExist());

        verify(loginAttemptService).onSuccess("alice", "127.0.0.1");
        verify(loginAttemptService, never()).onFailure(anyString(), anyString());
        verifyNoInteractions(adminService);
    }

    @Test
    @DisplayName("login：ADMIN 角色分派 adminService.login（不调用 userService），成功后 onSuccess")
    void adminLoginDispatchesToAdminService() throws Exception {
        when(adminService.login(any(Account.class))).thenReturn((Account) loggedUser("root", "ADMIN", 1));

        postLogin(creds("root", "Abc12345", "ADMIN"))
                .andExpect(jsonPath("$.code").value("200"))
                .andExpect(jsonPath("$.data.role").value("ADMIN"));

        verify(loginAttemptService).onSuccess("root", "127.0.0.1");
        verifyNoInteractions(userService);
    }

    @Test
    @DisplayName("login：账号或密码错误抛 CustomException(5003) 透传，并调用 onFailure(username, ip) 记录失败")
    void loginFailureRecordsAttemptAndReturns5003() throws Exception {
        doThrow(new CustomException(ResultCodeEnum.USER_ACCOUNT_ERROR)).when(userService).login(any(Account.class));

        postLogin(creds("alice", "WrongPass1", "USER"))
                .andExpect(jsonPath("$.code").value("5003"))
                .andExpect(jsonPath("$.msg").value("账号或密码错误"));

        verify(loginAttemptService).onFailure("alice", "127.0.0.1");
        verify(loginAttemptService, never()).onSuccess(anyString(), anyString());
    }

    @Test
    @DisplayName("login：默认 trusted-proxies 为空时忽略伪造的 X-Forwarded-For，限流键仍用 remoteAddr")
    void spoofedForwardedForIgnoredByDefault() throws Exception {
        when(userService.login(any(Account.class))).thenReturn((Account) loggedUser("alice", "USER", 5));

        mockMvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Forwarded-For", "203.0.113.66")
                        .header("X-Real-IP", "203.0.113.77")
                        .content(objectMapper.writeValueAsString(creds("alice", "Abc12345", "USER"))))
                .andExpect(jsonPath("$.code").value("200"));

        verify(loginAttemptService).onSuccess("alice", "127.0.0.1");
        verify(loginAttemptService, never()).onSuccess("alice", "203.0.113.66");
        verify(loginAttemptService, never()).onSuccess("alice", "203.0.113.77");
    }

    @Test
    @DisplayName("login：可信代理命中时从右往左跳过可信代理，取第一个非可信地址作为客户端 IP")
    void trustedProxyParsesFirstForwardedForHop() throws Exception {
        ReflectionTestUtils.setField(controller, "trustedProxies", "10.0.0.1, 127.0.0.1");
        when(userService.login(any(Account.class))).thenReturn((Account) loggedUser("alice", "USER", 5));

        mockMvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Forwarded-For", "203.0.113.7, 10.0.0.1")
                        .content(objectMapper.writeValueAsString(creds("alice", "Abc12345", "USER"))))
                .andExpect(jsonPath("$.code").value("200"));

        verify(loginAttemptService).onSuccess("alice", "203.0.113.7");
    }

    @Test
    @DisplayName("login：可信代理时不采信 XFF 最左端伪造地址，只取右侧第一个非可信地址")
    void trustedProxyIgnoresSpoofedLeftmostForwardedFor() throws Exception {
        ReflectionTestUtils.setField(controller, "trustedProxies", "10.0.0.1, 127.0.0.1");
        when(userService.login(any(Account.class))).thenReturn((Account) loggedUser("alice", "USER", 5));

        mockMvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Forwarded-For", "1.2.3.4, 203.0.113.7, 10.0.0.1")
                        .content(objectMapper.writeValueAsString(creds("alice", "Abc12345", "USER"))))
                .andExpect(jsonPath("$.code").value("200"));

        verify(loginAttemptService).onSuccess("alice", "203.0.113.7");
        verify(loginAttemptService, never()).onSuccess("alice", "1.2.3.4");
    }

    @Test
    @DisplayName("login：可信代理且无 XFF 时回退 X-Real-IP")
    void trustedProxyFallsBackToRealIp() throws Exception {
        ReflectionTestUtils.setField(controller, "trustedProxies", "127.0.0.1");
        when(userService.login(any(Account.class))).thenReturn((Account) loggedUser("alice", "USER", 5));

        mockMvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Real-IP", "203.0.113.9")
                        .content(objectMapper.writeValueAsString(creds("alice", "Abc12345", "USER"))))
                .andExpect(jsonPath("$.code").value("200"));

        verify(loginAttemptService).onSuccess("alice", "203.0.113.9");
    }

    @Test
    @DisplayName("login：可信代理支持 CIDR——直接远端 127.0.0.1 命中 127.0.0.0/8 时解析 XFF")
    void trustedProxyCidrMatchesDirectProxy() throws Exception {
        ReflectionTestUtils.setField(controller, "trustedProxies", "127.0.0.0/8");
        when(userService.login(any(Account.class))).thenReturn((Account) loggedUser("alice", "USER", 5));

        mockMvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Forwarded-For", "203.0.113.7")
                        .content(objectMapper.writeValueAsString(creds("alice", "Abc12345", "USER"))))
                .andExpect(jsonPath("$.code").value("200"));

        verify(loginAttemptService).onSuccess("alice", "203.0.113.7");
    }

    @Test
    @DisplayName("login：可信代理 CIDR 网段内的转发跳被跳过，只取右侧第一个非可信地址")
    void trustedProxyCidrSkipsTrustedHopsFromRight() throws Exception {
        ReflectionTestUtils.setField(controller, "trustedProxies", "127.0.0.0/8, 172.31.0.0/24");
        when(userService.login(any(Account.class))).thenReturn((Account) loggedUser("alice", "USER", 5));

        mockMvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Forwarded-For", "1.2.3.4, 203.0.113.7, 172.31.0.5")
                        .content(objectMapper.writeValueAsString(creds("alice", "Abc12345", "USER"))))
                .andExpect(jsonPath("$.code").value("200"));

        verify(loginAttemptService).onSuccess("alice", "203.0.113.7");
        verify(loginAttemptService, never()).onSuccess("alice", "1.2.3.4");
        verify(loginAttemptService, never()).onSuccess("alice", "172.31.0.5");
    }

    // ---------- 注册 ----------

    @Test
    @DisplayName("register：合法注册请求返回 code=200 与 userService.register 返回的 id")
    void registerValidReturnsNewId() throws Exception {
        User created = JwtTestSupport.user(42, 0);
        when(userService.register(any(RegisterDTO.class))).thenReturn(created);

        mockMvc.perform(post("/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(creds("new_user1", "Abc12345", null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("200"))
                .andExpect(jsonPath("$.data").value(42));

        ArgumentCaptor<RegisterDTO> captor = ArgumentCaptor.forClass(RegisterDTO.class);
        verify(userService).register(captor.capture());
        assertThat(captor.getValue().getUsername()).isEqualTo("new_user1");
        assertThat(captor.getValue().getPassword()).isEqualTo("Abc12345");
    }

    @Test
    @DisplayName("register：用户名非法被 @Valid 拦截返回 400 与约束文案，不调用 userService")
    void registerInvalidRejectedByValidation() throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", "x");
        body.put("password", "Abc12345");

        mockMvc.perform(post("/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("用户名须为3-20位字母、数字或下划线"));
        verifyNoInteractions(userService);
    }

    // ---------- 修改密码 ----------

    @Test
    @DisplayName("updatePassword：未登录返回 5002 用户未登录")
    void updatePasswordNotLoggedIn() throws Exception {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.anonymous());

            mockMvc.perform(put("/updatePassword").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"password\":\"Old12345\",\"newPassword\":\"New12345\"}"))
                    .andExpect(jsonPath("$.code").value("5002"))
                    .andExpect(jsonPath("$.msg").value("用户未登录"));
        }
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("updatePassword：缺少原密码或新密码返回 4001 参数缺失")
    void updatePasswordMissingFieldReturns4001() throws Exception {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));

            mockMvc.perform(put("/updatePassword").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"password\":\"Old12345\"}"))
                    .andExpect(jsonPath("$.code").value("4001"))
                    .andExpect(jsonPath("$.msg").value("参数缺失"));
        }
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("updatePassword：新密码强度不足返回 400 与文案，不调用服务")
    void updatePasswordWeakNewPasswordRejected() throws Exception {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));

            mockMvc.perform(put("/updatePassword").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"password\":\"Old12345\",\"newPassword\":\"abcdefgh\"}"))
                    .andExpect(jsonPath("$.code").value("400"))
                    .andExpect(jsonPath("$.msg").value("新密码须为8-32位且同时包含字母和数字"));
        }
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("updatePassword：当前为普通用户但请求体伪造 role=ADMIN——只按认证上下文分派 userService.updatePassword")
    void updatePasswordDispatchesByAuthenticatedRoleNotBodyRole() throws Exception {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));

            mockMvc.perform(put("/updatePassword").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"admin\",\"role\":\"ADMIN\",\"password\":\"Old12345\",\"newPassword\":\"New12345\"}"))
                    .andExpect(jsonPath("$.code").value("200"));
        }
        verify(userService).updatePassword(any(Account.class));
        verify(adminService, never()).updatePassword(any(Account.class));
    }

    @Test
    @DisplayName("updatePassword：管理员按认证上下文分派 adminService.updatePassword，不调用 userService")
    void updatePasswordAdminDispatchesToAdminService() throws Exception {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));

            mockMvc.perform(put("/updatePassword").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"password\":\"Old12345\",\"newPassword\":\"New12345\",\"role\":\"USER\"}"))
                    .andExpect(jsonPath("$.code").value("200"));
        }
        verify(adminService).updatePassword(any(Account.class));
        verify(userService, never()).updatePassword(any(Account.class));
        verify(loginAttemptService, never()).onSuccess(eq("admin"), anyString());
    }
}
