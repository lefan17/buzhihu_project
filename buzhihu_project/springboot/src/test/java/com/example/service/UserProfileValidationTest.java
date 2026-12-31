package com.example.service;

import com.example.dto.UserProfileUpdateDTO;
import com.example.exception.CustomException;
import com.example.mapper.UserMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * P1-7 回归测试：资料更新空字段/非法字段被校验拦截（不再生成空 SET 导致 500）。
 */
@ExtendWith(MockitoExtension.class)
class UserProfileValidationTest {

    @Mock UserMapper userMapper;

    @InjectMocks UserService userService;

    private static void assertCode(Throwable e, String code, String msgPart) {
        assertThat(e).isInstanceOf(CustomException.class);
        CustomException ce = (CustomException) e;
        assertThat(ce.getCode()).isEqualTo(code);
        assertThat(ce.getMsg()).contains(msgPart);
    }

    @Test
    @DisplayName("updateProfile：只有 id、无任何字段 → 400 至少需要修改一个资料字段，不触达 Mapper")
    void emptyProfileUpdateRejected() {
        UserProfileUpdateDTO dto = new UserProfileUpdateDTO();
        dto.setId(1);
        assertThatThrownBy(() -> userService.updateProfile(dto))
                .satisfies(e -> assertCode(e, "400", "至少需要修改一个资料字段"));

        UserProfileUpdateDTO blank = new UserProfileUpdateDTO();
        blank.setId(1);
        blank.setName("  ");
        assertThatThrownBy(() -> userService.updateProfile(blank))
                .satisfies(e -> assertCode(e, "400", "至少需要修改一个资料字段"));
        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("updateProfile：非法邮箱 / 非法生日 / 非法性别 → 400，不触达 Mapper")
    void invalidProfileFieldsRejected() {
        UserProfileUpdateDTO badEmail = new UserProfileUpdateDTO();
        badEmail.setId(1);
        badEmail.setEmail("not-an-email");
        assertThatThrownBy(() -> userService.updateProfile(badEmail))
                .satisfies(e -> assertCode(e, "400", "邮箱格式不正确"));

        UserProfileUpdateDTO badBirth = new UserProfileUpdateDTO();
        badBirth.setId(1);
        badBirth.setBirth("2000/01/01");
        assertThatThrownBy(() -> userService.updateProfile(badBirth))
                .satisfies(e -> assertCode(e, "400", "生日格式须为 yyyy-MM-dd"));

        UserProfileUpdateDTO badSex = new UserProfileUpdateDTO();
        badSex.setId(1);
        badSex.setSex("未知");
        assertThatThrownBy(() -> userService.updateProfile(badSex))
                .satisfies(e -> assertCode(e, "400", "性别取值不合法"));

        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("updateProfile：合法字段调用 Mapper")
    void validProfileUpdateCallsMapper() {
        UserProfileUpdateDTO dto = new UserProfileUpdateDTO();
        dto.setId(1);
        dto.setName("新名字");
        dto.setEmail("new@xm.com");
        dto.setBirth("2000-01-15");

        userService.updateProfile(dto);

        verify(userMapper).updateProfile(dto);
    }
}
