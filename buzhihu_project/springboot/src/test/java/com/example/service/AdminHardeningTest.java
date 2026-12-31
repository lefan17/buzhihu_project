package com.example.service;

import com.example.entity.Admin;
import com.example.exception.CustomException;
import com.example.mapper.AdminMapper;
import com.example.support.JwtTestSupport;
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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P1-2 回归测试：管理员更新白名单（密码/角色/用户名/tokenVersion 不可被 updateById 修改）与删除保护。
 */
@ExtendWith(MockitoExtension.class)
class AdminHardeningTest {

    @Mock
    private AdminMapper adminMapper;

    @InjectMocks
    private AdminService adminService;

    private static void assertCode(Throwable e, String code, String msgPart) {
        assertThat(e).isInstanceOf(CustomException.class);
        CustomException ce = (CustomException) e;
        assertThat(ce.getCode()).isEqualTo(code);
        assertThat(ce.getMsg()).contains(msgPart);
    }

    @Test
    @DisplayName("updateById：请求体中的 password/role/username/tokenVersion 被忽略，仅 name/phone/email/avatar 可改")
    void updateOnlyWhitelistedFields() {
        when(adminMapper.selectById(2)).thenReturn(JwtTestSupport.admin(2, 0));
        Admin input = new Admin();
        input.setId(2);
        input.setName(" 新名字 ");
        input.setPhone("13800000000");
        input.setEmail("new@xm.com");
        input.setAvatar("/files/avatar.png");
        input.setPassword("plaintext123");
        input.setRole("USER");
        input.setUsername("hacked_admin");
        input.setTokenVersion(9);

        adminService.updateById(input);

        ArgumentCaptor<Admin> captor = ArgumentCaptor.forClass(Admin.class);
        verify(adminMapper).updateById(captor.capture());
        Admin sent = captor.getValue();
        assertThat(sent.getId()).isEqualTo(2);
        assertThat(sent.getName()).isEqualTo("新名字");
        assertThat(sent.getPhone()).isEqualTo("13800000000");
        assertThat(sent.getEmail()).isEqualTo("new@xm.com");
        assertThat(sent.getAvatar()).isEqualTo("/files/avatar.png");
        assertThat(sent.getPassword()).isNull();
        assertThat(sent.getRole()).isNull();
        assertThat(sent.getUsername()).isNull();
        assertThat(sent.getTokenVersion()).isNull();
    }

    @Test
    @DisplayName("updateById：管理员不存在返回 404；邮箱格式非法返回 400；均不执行 updateById")
    void updateRejectsMissingAdminAndInvalidEmail() {
        when(adminMapper.selectById(99)).thenReturn(null);
        Admin missing = new Admin();
        missing.setId(99);
        missing.setName("x");
        assertThatThrownBy(() -> adminService.updateById(missing))
                .satisfies(e -> assertCode(e, "404", "管理员不存在"));

        when(adminMapper.selectById(2)).thenReturn(JwtTestSupport.admin(2, 0));
        Admin badEmail = new Admin();
        badEmail.setId(2);
        badEmail.setEmail("not-an-email");
        assertThatThrownBy(() -> adminService.updateById(badEmail))
                .satisfies(e -> assertCode(e, "400", "邮箱格式不正确"));

        verify(adminMapper, never()).updateById(any(Admin.class));
    }

    @Test
    @DisplayName("deleteById：不能删除当前登录的管理员")
    void deleteSelfRejected() {
        when(adminMapper.selectById(1)).thenReturn(JwtTestSupport.admin(1, 0));
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            assertThatThrownBy(() -> adminService.deleteById(1))
                    .satisfies(e -> assertCode(e, "400", "不能删除当前登录的管理员"));
        }
        verify(adminMapper, never()).deleteById(any());
    }

    @Test
    @DisplayName("deleteById：只剩最后一个管理员时拒绝删除")
    void deleteLastAdminRejected() {
        when(adminMapper.selectById(1)).thenReturn(JwtTestSupport.admin(1, 0));
        when(adminMapper.selectAll(isNull())).thenReturn(List.of(JwtTestSupport.admin(1, 0)));
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(2, "ADMIN"));
            assertThatThrownBy(() -> adminService.deleteById(1))
                    .satisfies(e -> assertCode(e, "400", "至少保留一个管理员账号"));
        }
        verify(adminMapper, never()).deleteById(any());
    }

    @Test
    @DisplayName("deleteById：目标不存在返回 404；存在其他管理员时删除成功")
    void deleteMissingAndDeleteOtherAdmin() {
        when(adminMapper.selectById(99)).thenReturn(null);
        assertThatThrownBy(() -> adminService.deleteById(99))
                .satisfies(e -> assertCode(e, "404", "管理员不存在"));

        when(adminMapper.selectById(2)).thenReturn(JwtTestSupport.admin(2, 0));
        when(adminMapper.selectAll(isNull())).thenReturn(List.of(JwtTestSupport.admin(1, 0), JwtTestSupport.admin(2, 0)));
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            adminService.deleteById(2);
        }
        verify(adminMapper).deleteById(2);
    }
}
