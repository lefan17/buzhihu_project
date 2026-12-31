package com.example.service;

import cn.hutool.crypto.SecureUtil;
import com.example.entity.Account;
import com.example.entity.Admin;
import com.example.exception.CustomException;
import com.example.mapper.AdminMapper;
import com.example.support.JwtTestSupport;
import com.example.utils.PasswordUtils;
import com.example.utils.TokenUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * AdminService 单元测试（Mockito mock AdminMapper，调用真实 Service 逻辑）。
 * 验证点：新增管理员强制 role=ADMIN、密码 BCrypt；登录成功/失败/封禁无关；历史 MD5 升级；
 * 改密调用 updatePasswordAndIncrementTokenVersion 使 token_version 递增，旧 token 立即失效。
 */
@ExtendWith(MockitoExtension.class)
class AdminServiceTest {

    @Mock
    private AdminMapper adminMapper;

    @InjectMocks
    private AdminService adminService;

    private static void assertCustomCode(Throwable e, String code, String msgPart) {
        assertThat(e).isInstanceOf(CustomException.class);
        CustomException ce = (CustomException) e;
        assertThat(ce.getCode()).isEqualTo(code);
        assertThat(ce.getMsg()).contains(msgPart);
    }

    private Admin newAdmin(String username, String password) {
        Admin admin = new Admin();
        admin.setUsername(username);
        admin.setPassword(password);
        return admin;
    }

    @Test
    @DisplayName("add：请求体指定 role=USER 会被强制覆盖为 ADMIN；密码 BCrypt 存储；返回 Mapper 回填的 id")
    void addForcesAdminRoleAndHashesPassword() {
        Admin input = newAdmin("root_01", "Abc12345");
        input.setRole("USER");
        input.setTokenVersion(5);
        when(adminMapper.selectByUsername("root_01")).thenReturn(null);
        doAnswer(inv -> {
            Admin arg = inv.getArgument(0);
            arg.setId(9);
            return 1;
        }).when(adminMapper).insert(any(Admin.class));

        Integer id = adminService.add(input);

        assertThat(id).isEqualTo(9);
        assertThat(input.getRole()).isEqualTo("ADMIN");
        assertThat(input.getTokenVersion()).isZero();
        assertThat(input.getName()).isEqualTo("root_01");
        assertThat(input.getPassword()).startsWith("$2").hasSize(60).isNotEqualTo("Abc12345");
        assertThat(PasswordUtils.matches("Abc12345", input.getPassword())).isTrue();
        ArgumentCaptor<Admin> captor = ArgumentCaptor.forClass(Admin.class);
        verify(adminMapper).insert(captor.capture());
        assertThat(captor.getValue().getRole()).isEqualTo("ADMIN");
    }

    @Test
    @DisplayName("add：弱密码被拒（400，文案区分管理员），不触达 Mapper")
    void addRejectsWeakPassword() {
        assertThatThrownBy(() -> adminService.add(newAdmin("root_01", "abcdefgh")))
                .satisfies(e -> assertCustomCode(e, "400", "管理员密码须为8-32位且同时包含字母和数字"));
        assertThatThrownBy(() -> adminService.add(newAdmin("root_01", "1234567")))
                .satisfies(e -> assertCustomCode(e, "400", "管理员密码须为"));
        verifyNoInteractions(adminMapper);
    }

    @Test
    @DisplayName("add：用户名非法/已存在被拒，不执行 insert")
    void addRejectsInvalidOrDuplicateUsername() {
        assertThatThrownBy(() -> adminService.add(newAdmin("a!", "Abc12345")))
                .satisfies(e -> assertCustomCode(e, "400", "用户名须为3-20位字母、数字或下划线"));

        when(adminMapper.selectByUsername("root_01")).thenReturn(newAdmin("root_01", "x"));
        assertThatThrownBy(() -> adminService.add(newAdmin("root_01", "Abc12345")))
                .satisfies(e -> assertCustomCode(e, "5001", "用户名已存在"));
        verify(adminMapper, never()).insert(any(Admin.class));
    }

    @Test
    @DisplayName("login：密码正确时签发 userId-ADMIN 与 tokenVersion 的 token；失败统一 5003")
    void loginSuccessAndFailure() {
        Admin dbAdmin = JwtTestSupport.admin(3, 1);
        dbAdmin.setUsername("root");
        dbAdmin.setPassword(PasswordUtils.encode("Abc12345"));
        when(adminMapper.selectByUsername("root")).thenReturn(dbAdmin);
        when(adminMapper.selectByUsername("ghost")).thenReturn(null);

        Account ok = new Account();
        ok.setUsername("root");
        ok.setPassword("Abc12345");
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(() -> TokenUtils.createToken(anyString(), any())).thenReturn("admin-token");

            Account logged = adminService.login(ok);

            assertThat(logged.getToken()).isEqualTo("admin-token");
            mocked.verify(() -> TokenUtils.createToken("3-ADMIN", 1));
        }

        Account wrong = new Account();
        wrong.setUsername("root");
        wrong.setPassword("WrongPass1");
        assertThatThrownBy(() -> adminService.login(wrong))
                .satisfies(e -> assertCustomCode(e, "5003", "账号或密码错误"));

        Account ghost = new Account();
        ghost.setUsername("ghost");
        ghost.setPassword("Abc12345");
        assertThatThrownBy(() -> adminService.login(ghost))
                .satisfies(e -> assertCustomCode(e, "5003", "账号或密码错误"));
    }

    @Test
    @DisplayName("login：历史 MD5 密文登录成功后升级为 BCrypt 并 updateById 落库")
    void loginUpgradesLegacyMd5Hash() {
        Admin dbAdmin = JwtTestSupport.admin(3, 0);
        dbAdmin.setUsername("root");
        dbAdmin.setPassword(SecureUtil.md5("Abc12345"));
        when(adminMapper.selectByUsername("root")).thenReturn(dbAdmin);
        Account input = new Account();
        input.setUsername("root");
        input.setPassword("Abc12345");

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(() -> TokenUtils.createToken(anyString(), any())).thenReturn("admin-token");

            adminService.login(input);
        }

        ArgumentCaptor<Admin> captor = ArgumentCaptor.forClass(Admin.class);
        verify(adminMapper).updateById(captor.capture());
        assertThat(captor.getValue().getPassword()).startsWith("$2");
        assertThat(PasswordUtils.matches("Abc12345", captor.getValue().getPassword())).isTrue();
    }

    @Test
    @DisplayName("updatePassword：校验旧密码后调用 updatePasswordAndIncrementTokenVersion，新密码 BCrypt、tokenVersion +1")
    void updatePasswordIncrementsTokenVersion() {
        Admin dbAdmin = JwtTestSupport.admin(3, 4);
        dbAdmin.setPassword(PasswordUtils.encode("OldPass12"));
        when(adminMapper.selectById(3)).thenReturn(dbAdmin);
        Account request = new Account();
        request.setPassword("OldPass12");
        request.setNewPassword("NewPass34");
        request.setUsername("other_admin"); // 不信任请求体身份

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(3, "ADMIN"));

            adminService.updatePassword(request);
        }

        ArgumentCaptor<String> encodedCaptor = ArgumentCaptor.forClass(String.class);
        verify(adminMapper).updatePasswordAndIncrementTokenVersion(eq(3), encodedCaptor.capture());
        String encoded = encodedCaptor.getValue();
        assertThat(encoded).startsWith("$2").isNotEqualTo("NewPass34");
        assertThat(PasswordUtils.matches("NewPass34", encoded)).isTrue();
        assertThat(dbAdmin.getPassword()).isEqualTo(encoded);
        assertThat(dbAdmin.getTokenVersion()).isEqualTo(5);
        verify(adminMapper).selectById(3);
    }

    @Test
    @DisplayName("updatePassword：原密码错误抛 5005，不更新密码、不递增版本")
    void updatePasswordWrongOldPasswordRejected() {
        Admin dbAdmin = JwtTestSupport.admin(3, 4);
        dbAdmin.setPassword(PasswordUtils.encode("OldPass12"));
        when(adminMapper.selectById(3)).thenReturn(dbAdmin);
        Account request = new Account();
        request.setPassword("WrongOld1");
        request.setNewPassword("NewPass34");

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(3, "ADMIN"));

            assertThatThrownBy(() -> adminService.updatePassword(request))
                    .satisfies(e -> assertCustomCode(e, "5005", "原密码输入错误"));
        }
        verify(adminMapper, never()).updatePasswordAndIncrementTokenVersion(any(), any());
    }

    @Test
    @DisplayName("updatePassword：新密码强度不足抛 400，不调用改密 Mapper")
    void updatePasswordWeakNewPasswordRejected() {
        Admin dbAdmin = JwtTestSupport.admin(3, 4);
        dbAdmin.setPassword(PasswordUtils.encode("OldPass12"));
        when(adminMapper.selectById(3)).thenReturn(dbAdmin);
        Account request = new Account();
        request.setPassword("OldPass12");
        request.setNewPassword("12345678"); // 缺字母

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(3, "ADMIN"));

            assertThatThrownBy(() -> adminService.updatePassword(request))
                    .satisfies(e -> assertCustomCode(e, "400", "新密码须为8-32位且同时包含字母和数字"));
        }
        verify(adminMapper, never()).updatePasswordAndIncrementTokenVersion(any(), any());
    }

    @Test
    @DisplayName("updatePassword：未登录或当前管理员记录不存在时抛 5004，不调用改密 Mapper")
    void updatePasswordMissingCurrentAdminRejected() {
        Account request = new Account();
        request.setPassword("OldPass12");
        request.setNewPassword("NewPass34");

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.anonymous());
            assertThatThrownBy(() -> adminService.updatePassword(request))
                    .satisfies(e -> assertCustomCode(e, "5004", "用户不存在"));
        }
        verifyNoInteractions(adminMapper);

        when(adminMapper.selectById(3)).thenReturn(null);
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(3, "ADMIN"));
            assertThatThrownBy(() -> adminService.updatePassword(request))
                    .satisfies(e -> assertCustomCode(e, "5004", "用户不存在"));
        }
        verify(adminMapper, never()).updatePasswordAndIncrementTokenVersion(any(), any());
    }
}
