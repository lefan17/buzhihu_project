package com.example.service;

import cn.hutool.crypto.SecureUtil;
import com.example.common.enums.ResultCodeEnum;
import com.example.dto.RegisterDTO;
import com.example.entity.Account;
import com.example.entity.User;
import com.example.exception.CustomException;
import com.example.mapper.UserMapper;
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
import org.springframework.dao.DuplicateKeyException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * UserService 单元测试（Mockito mock Mapper，调用真实 Service 逻辑）。
 * 验证点：注册/新增强制 role=USER、防自封 ADMIN、密码 BCrypt 存储；登录成功/失败/封禁/历史 MD5 升级；
 * 改密路径 token_version 递增（调用专用 Mapper 方法）且不信任请求体身份。
 */
@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserMapper userMapper;

    @InjectMocks
    private UserService userService;

    private static void assertCustomCode(Throwable e, String code, String msgPart) {
        assertThat(e).isInstanceOf(CustomException.class);
        CustomException ce = (CustomException) e;
        assertThat(ce.getCode()).isEqualTo(code);
        assertThat(ce.getMsg()).contains(msgPart);
    }

    private User newUser(String username, String password) {
        User user = new User();
        user.setUsername(username);
        user.setPassword(password);
        return user;
    }

    // ---------- 注册 / 新增：角色强制与密码哈希 ----------

    @Test
    @DisplayName("add：请求体自封 ADMIN/自定义 status/tokenVersion 一律被覆盖为 USER/0/0，密码 BCrypt 存储")
    void addForcesUserRoleAndHashesPassword() {
        User input = newUser("alice_01", "Abc12345");
        input.setRole("ADMIN");
        input.setStatus("1");
        input.setTokenVersion(99);
        input.setName("张三");
        when(userMapper.selectByUsername("alice_01")).thenReturn(null);

        User saved = userService.add(input);

        assertThat(saved.getRole()).isEqualTo("USER");
        assertThat(saved.getStatus()).isEqualTo("0");
        assertThat(saved.getTokenVersion()).isZero();
        assertThat(saved.getName()).isEqualTo("张三");
        assertThat(saved.getCreateTime()).isNotNull();
        // 密码不以明文存储，且密文可通过 BCrypt 校验回原密码
        assertThat(saved.getPassword()).startsWith("$2").hasSize(60).isNotEqualTo("Abc12345");
        assertThat(PasswordUtils.matches("Abc12345", saved.getPassword())).isTrue();

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        assertThat(captor.getValue().getRole()).isEqualTo("USER");
        assertThat(captor.getValue().getStatus()).isEqualTo("0");
        assertThat(captor.getValue().getPassword()).isEqualTo(saved.getPassword());
    }

    @Test
    @DisplayName("add：姓名为空时默认使用用户名")
    void addDefaultsNameToUsername() {
        when(userMapper.selectByUsername("bob_02")).thenReturn(null);

        User saved = userService.add(newUser("bob_02", "Abc12345"));

        assertThat(saved.getName()).isEqualTo("bob_02");
        verify(userMapper).insert(any(User.class));
    }

    @Test
    @DisplayName("add：用户名为 null 或不符合 3-20 位字母数字下划线规则时被拒（400），不触达 Mapper")
    void addRejectsInvalidUsername() {
        for (String bad : new String[]{null, "ab", "a".repeat(21), "bad-name", "中文名"}) {
            User input = newUser(bad, "Abc12345");
            assertThatThrownBy(() -> userService.add(input))
                    .satisfies(e -> assertCustomCode(e, "400", "用户名须为3-20位字母、数字或下划线"));
        }
        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("add：弱密码（过短/纯字母/纯数字）被拒（400），不触达 Mapper")
    void addRejectsWeakPassword() {
        for (String weak : new String[]{"abc1234", "abcdefgh", "12345678", "a".repeat(32) + "1", null}) {
            User input = newUser("alice_01", weak);
            assertThatThrownBy(() -> userService.add(input))
                    .satisfies(e -> assertCustomCode(e, "400", "密码须为8-32位且同时包含字母和数字"));
        }
        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("add：用户名已存在时抛 5001 用户名已存在，不执行 insert")
    void addRejectsDuplicateUsername() {
        when(userMapper.selectByUsername("alice_01")).thenReturn(newUser("alice_01", "whatever"));

        assertThatThrownBy(() -> userService.add(newUser("alice_01", "Abc12345")))
                .satisfies(e -> assertCustomCode(e, "5001", "用户名已存在"));
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    @DisplayName("add：并发下唯一键冲突（DuplicateKeyException）被转换为 5001 用户名已存在")
    void addMapsDuplicateKeyToUserExist() {
        when(userMapper.selectByUsername("alice_01")).thenReturn(null);
        doThrow(new DuplicateKeyException("uk_username")).when(userMapper).insert(any(User.class));

        assertThatThrownBy(() -> userService.add(newUser("alice_01", "Abc12345")))
                .satisfies(e -> assertCustomCode(e, "5001", "用户名已存在"));
    }

    @Test
    @DisplayName("register：DTO 注册走 add 逻辑，落库角色恒为 USER、密码为 BCrypt 哈希")
    void registerForcesUserRole() {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername("carol_03");
        dto.setPassword("Abc12345");
        when(userMapper.selectByUsername("carol_03")).thenReturn(null);

        User saved = userService.register(dto);

        assertThat(saved.getRole()).isEqualTo("USER");
        assertThat(saved.getStatus()).isEqualTo("0");
        assertThat(saved.getTokenVersion()).isZero();
        assertThat(PasswordUtils.matches("Abc12345", saved.getPassword())).isTrue();
        verify(userMapper).insert(saved);
    }

    // ---------- 登录 ----------

    @Test
    @DisplayName("login：密码正确时签发 userId-USER 与 tokenVersion 的 token，且不触发密码升级")
    void loginSuccessIssuesToken() {
        User dbUser = JwtTestSupport.user(5, 2);
        dbUser.setUsername("alice");
        dbUser.setPassword(PasswordUtils.encode("Abc12345"));
        when(userMapper.selectByUsername("alice")).thenReturn(dbUser);

        Account input = new Account();
        input.setUsername("alice");
        input.setPassword("Abc12345");

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(() -> TokenUtils.createToken(anyString(), any())).thenReturn("signed-token");

            Account logged = userService.login(input);

            assertThat(logged.getToken()).isEqualTo("signed-token");
            assertThat(logged.getId()).isEqualTo(5);
            mocked.verify(() -> TokenUtils.createToken("5-USER", 2));
        }
        verify(userMapper, never()).updateById(any(User.class));
    }

    @Test
    @DisplayName("login：账号不存在与密码错误返回同一错误 5003“账号或密码错误”（防账号枚举）")
    void loginUnknownUserAndWrongPasswordShareSameError() {
        when(userMapper.selectByUsername("ghost")).thenReturn(null);
        Account ghost = new Account();
        ghost.setUsername("ghost");
        ghost.setPassword("Abc12345");
        assertThatThrownBy(() -> userService.login(ghost))
                .satisfies(e -> assertCustomCode(e, "5003", "账号或密码错误"));

        User dbUser = JwtTestSupport.user(5, 0);
        dbUser.setUsername("alice");
        dbUser.setPassword(PasswordUtils.encode("Abc12345"));
        when(userMapper.selectByUsername("alice")).thenReturn(dbUser);
        Account wrong = new Account();
        wrong.setUsername("alice");
        wrong.setPassword("WrongPass1");

        assertThatThrownBy(() -> userService.login(wrong))
                .satisfies(e -> assertCustomCode(e, "5003", "账号或密码错误"));
    }

    @Test
    @DisplayName("login：密码正确但账号已封禁（status=1）抛 5007")
    void loginBannedUserRejected() {
        User banned = JwtTestSupport.user(5, 0);
        banned.setUsername("alice");
        banned.setPassword(PasswordUtils.encode("Abc12345"));
        banned.setStatus("1");
        when(userMapper.selectByUsername("alice")).thenReturn(banned);
        Account input = new Account();
        input.setUsername("alice");
        input.setPassword("Abc12345");

        assertThatThrownBy(() -> userService.login(input))
                .satisfies(e -> assertCustomCode(e, "5007", "账号已被封禁"));
    }

    @Test
    @DisplayName("login：历史 MD5 密文校验通过后自动升级为 BCrypt 并 updateById 落库")
    void loginUpgradesLegacyMd5Hash() {
        User dbUser = JwtTestSupport.user(5, 0);
        dbUser.setUsername("alice");
        dbUser.setPassword(SecureUtil.md5("Abc12345")); // 历史 MD5
        when(userMapper.selectByUsername("alice")).thenReturn(dbUser);
        Account input = new Account();
        input.setUsername("alice");
        input.setPassword("Abc12345");

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(() -> TokenUtils.createToken(anyString(), any())).thenReturn("signed-token");

            Account logged = userService.login(input);

            assertThat(logged.getToken()).isEqualTo("signed-token");
        }
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(captor.capture());
        assertThat(captor.getValue().getPassword()).startsWith("$2").isNotEqualTo(SecureUtil.md5("Abc12345"));
        assertThat(PasswordUtils.matches("Abc12345", captor.getValue().getPassword())).isTrue();
        assertThat(PasswordUtils.isLegacy(captor.getValue().getPassword())).isFalse();
    }

    // ---------- 改密：token_version 递增 ----------

    @Test
    @DisplayName("updatePassword：以当前登录用户为准，校验旧密码后调用 updatePasswordAndIncrementTokenVersion，新密码 BCrypt 且版本 +1")
    void updatePasswordIncrementsTokenVersion() {
        User dbUser = JwtTestSupport.user(7, 2);
        dbUser.setPassword(PasswordUtils.encode("OldPass12"));
        when(userMapper.selectById(7)).thenReturn(dbUser);
        Account request = new Account();
        request.setPassword("OldPass12");
        request.setNewPassword("NewPass34");
        request.setUsername("someone_else"); // 请求体身份不被信任

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));

            userService.updatePassword(request);
        }

        ArgumentCaptor<String> encodedCaptor = ArgumentCaptor.forClass(String.class);
        verify(userMapper).updatePasswordAndIncrementTokenVersion(eq(7), encodedCaptor.capture());
        String encoded = encodedCaptor.getValue();
        assertThat(encoded).startsWith("$2").isNotEqualTo("NewPass34");
        assertThat(PasswordUtils.matches("NewPass34", encoded)).isTrue();
        assertThat(PasswordUtils.matches("OldPass12", encoded)).isFalse();
        // 内存中的用户对象同步：密码已替换、tokenVersion 由 2 递增到 3
        assertThat(dbUser.getPassword()).isEqualTo(encoded);
        assertThat(dbUser.getTokenVersion()).isEqualTo(3);
        verify(userMapper).selectById(7);
    }

    @Test
    @DisplayName("updatePassword：原密码错误抛 5005，不更新密码、不递增版本")
    void updatePasswordWrongOldPasswordRejected() {
        User dbUser = JwtTestSupport.user(7, 2);
        dbUser.setPassword(PasswordUtils.encode("OldPass12"));
        when(userMapper.selectById(7)).thenReturn(dbUser);
        Account request = new Account();
        request.setPassword("WrongOld1");
        request.setNewPassword("NewPass34");

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));

            assertThatThrownBy(() -> userService.updatePassword(request))
                    .satisfies(e -> assertCustomCode(e, "5005", "原密码输入错误"));
        }
        verify(userMapper, never()).updatePasswordAndIncrementTokenVersion(any(), any());
    }

    @Test
    @DisplayName("updatePassword：新密码强度不足抛 400，不更新密码、不递增版本")
    void updatePasswordWeakNewPasswordRejected() {
        User dbUser = JwtTestSupport.user(7, 2);
        dbUser.setPassword(PasswordUtils.encode("OldPass12"));
        when(userMapper.selectById(7)).thenReturn(dbUser);
        Account request = new Account();
        request.setPassword("OldPass12");
        request.setNewPassword("abcdefgh"); // 缺数字

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));

            assertThatThrownBy(() -> userService.updatePassword(request))
                    .satisfies(e -> assertCustomCode(e, "400", "新密码须为8-32位且同时包含字母和数字"));
        }
        verify(userMapper, never()).updatePasswordAndIncrementTokenVersion(any(), any());
    }

    @Test
    @DisplayName("updatePassword：未登录（当前用户为空账号）抛 5004，不查询 Mapper")
    void updatePasswordNotLoggedInRejected() {
        Account request = new Account();
        request.setPassword("OldPass12");
        request.setNewPassword("NewPass34");

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.anonymous());

            assertThatThrownBy(() -> userService.updatePassword(request))
                    .satisfies(e -> assertCustomCode(e, "5004", "用户不存在"));
        }
        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("updatePassword：当前用户查无记录时抛 5004，不调用改密 Mapper")
    void updatePasswordMissingDbUserRejected() {
        when(userMapper.selectById(7)).thenReturn(null);
        Account request = new Account();
        request.setPassword("OldPass12");
        request.setNewPassword("NewPass34");

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));

            assertThatThrownBy(() -> userService.updatePassword(request))
                    .satisfies(e -> assertCustomCode(e, "5004", "用户不存在"));
        }
        verify(userMapper, never()).updatePasswordAndIncrementTokenVersion(any(), any());
    }
}
