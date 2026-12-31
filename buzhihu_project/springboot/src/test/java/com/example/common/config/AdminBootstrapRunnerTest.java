package com.example.common.config;

import com.example.common.enums.ResultCodeEnum;
import com.example.entity.Admin;
import com.example.exception.CustomException;
import com.example.service.AdminService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AdminBootstrapRunner 单元测试：只验证引导规则与幂等性（密码复杂度/BCrypt 由真实 AdminService 负责，真实库验证在人工验证阶段）。
 */
@ExtendWith(MockitoExtension.class)
class AdminBootstrapRunnerTest {

    @Mock
    private AdminService adminService;

    private AdminBootstrapRunner runner;

    @BeforeEach
    void setUp() {
        runner = new AdminBootstrapRunner();
        ReflectionTestUtils.setField(runner, "adminService", adminService);
    }

    private static Admin existingAdmin() {
        Admin admin = new Admin();
        admin.setId(1);
        admin.setUsername("admin");
        return admin;
    }

    @Test
    @DisplayName("admin 表为空且两个变量都配置：调用 AdminService.add 创建管理员，用户名 trim、密码原样传入（由 AdminService 加密）")
    void createsFirstAdminWhenTableEmptyAndEnvProvided() {
        when(adminService.selectAll(null)).thenReturn(Collections.emptyList());
        when(adminService.add(any(Admin.class))).thenReturn(42);
        ReflectionTestUtils.setField(runner, "adminUsername", "  bootstrap_admin  ");
        ReflectionTestUtils.setField(runner, "adminPassword", "StrongPass123");

        boolean created = runner.bootstrap();

        assertThat(created).isTrue();
        ArgumentCaptor<Admin> captor = ArgumentCaptor.forClass(Admin.class);
        verify(adminService, times(1)).add(captor.capture());
        assertThat(captor.getValue().getUsername()).isEqualTo("bootstrap_admin");
        assertThat(captor.getValue().getPassword()).isEqualTo("StrongPass123");
    }

    @Test
    @DisplayName("admin 表已有管理员：直接跳过（即使只配了一半变量也不报错、不调用 add）")
    void skipsWhenAdminExists() {
        when(adminService.selectAll(null)).thenReturn(List.of(existingAdmin()));
        ReflectionTestUtils.setField(runner, "adminUsername", "bootstrap_admin");
        ReflectionTestUtils.setField(runner, "adminPassword", null);

        assertThat(runner.bootstrap()).isFalse();
        verify(adminService, never()).add(any(Admin.class));
    }

    @Test
    @DisplayName("admin 表为空且两个变量都未配置：跳过（不报错、不调用 add）")
    void skipsWhenTableEmptyAndNoEnv() {
        when(adminService.selectAll(null)).thenReturn(Collections.emptyList());

        assertThat(runner.bootstrap()).isFalse();
        verify(adminService, never()).add(any(Admin.class));
    }

    @Test
    @DisplayName("admin 表为空且只配置用户名：抛明确异常指出缺少 ADMIN_BOOTSTRAP_PASSWORD，不调用 add")
    void failsWhenTableEmptyAndOnlyUsername() {
        when(adminService.selectAll(null)).thenReturn(Collections.emptyList());
        ReflectionTestUtils.setField(runner, "adminUsername", "bootstrap_admin");
        ReflectionTestUtils.setField(runner, "adminPassword", "   ");

        assertThatThrownBy(() -> runner.bootstrap())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("首次管理员引导配置不完整")
                .hasMessageContaining("ADMIN_BOOTSTRAP_PASSWORD");
        verify(adminService, never()).add(any(Admin.class));
    }

    @Test
    @DisplayName("admin 表为空且只配置密码：抛明确异常指出缺少 ADMIN_BOOTSTRAP_USERNAME，不调用 add")
    void failsWhenTableEmptyAndOnlyPassword() {
        when(adminService.selectAll(null)).thenReturn(Collections.emptyList());
        ReflectionTestUtils.setField(runner, "adminUsername", "");
        ReflectionTestUtils.setField(runner, "adminPassword", "StrongPass123");

        assertThatThrownBy(() -> runner.bootstrap())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("首次管理员引导配置不完整")
                .hasMessageContaining("ADMIN_BOOTSTRAP_USERNAME");
        verify(adminService, never()).add(any(Admin.class));
    }

    @Test
    @DisplayName("弱密码/非法用户名：AdminService.add 抛出的 CustomException 原样上抛（启动 fail-fast），不吞异常")
    void propagatesValidationErrorFromAdminService() {
        when(adminService.selectAll(null)).thenReturn(Collections.emptyList());
        when(adminService.add(any(Admin.class))).thenThrow(
                new CustomException(ResultCodeEnum.PARAM_ERROR.code, "管理员密码须为8-32位且同时包含字母和数字"));
        ReflectionTestUtils.setField(runner, "adminUsername", "bootstrap_admin");
        ReflectionTestUtils.setField(runner, "adminPassword", "weak");

        assertThatThrownBy(() -> runner.bootstrap())
                .isInstanceOf(CustomException.class)
                .satisfies(e -> {
                    CustomException ce = (CustomException) e;
                    assertThat(ce.getCode()).isEqualTo(ResultCodeEnum.PARAM_ERROR.code);
                    assertThat(ce.getMsg()).contains("管理员密码须为8-32位且同时包含字母和数字");
                });
    }

    @Test
    @DisplayName("幂等：第一次创建后，第二次启动 admin 表不再为空即跳过，不会重复调用 add")
    void secondRunSkipsAfterAdminCreated() {
        when(adminService.selectAll(null)).thenReturn(Collections.emptyList(), List.of(existingAdmin()));
        when(adminService.add(any(Admin.class))).thenReturn(42);
        ReflectionTestUtils.setField(runner, "adminUsername", "bootstrap_admin");
        ReflectionTestUtils.setField(runner, "adminPassword", "StrongPass123");

        assertThat(runner.bootstrap()).isTrue();
        assertThat(runner.bootstrap()).isFalse();
        verify(adminService, times(1)).add(any(Admin.class));
    }
}
