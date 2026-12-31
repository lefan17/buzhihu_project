package com.example.controller;

import com.example.common.Constants;
import com.example.common.config.JwtInterceptor;
import com.example.dto.ActivityAddDTO;
import com.example.dto.ActivityUpdateDTO;
import com.example.entity.Activity;
import com.example.exception.GlobalExceptionHandler;
import com.example.service.ActivityService;
import com.example.service.AdminService;
import com.example.service.UserService;
import com.example.support.JwtTestSupport;
import com.github.pagehelper.PageInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Arrays;
import java.util.Collections;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 活动权限跨层契约测试（方案甲）：真实 Spring MVC 路由 + 真实 JwtInterceptor + 真实 ActivityController
 * （仅 Service 被 mock），锁定「活动写操作仅管理员」在 HTTP 层的实际表现，防止拦截器规则、控制器映射、
 * 服务层实现三者再次漂移（历史上 JwtInterceptorTest 期望 403 而 ActivityServiceTest 期望普通用户成功）。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ActivityPermissionContractTest {

    private static final String USER_TOKEN = JwtTestSupport.token("7-USER", 0);
    private static final String ADMIN_TOKEN = JwtTestSupport.token("1-ADMIN", 0);

    private static final String ADD_BODY = "{\"name\":\"测试活动\",\"start\":\"2026-05-01\",\"end\":\"2026-05-02\","
            + "\"content\":\"<p>内容</p>\",\"descr\":\"简介\",\"maxCount\":10,\"userId\":8}";
    private static final String UPDATE_BODY = "{\"id\":10,\"name\":\"测试活动\",\"start\":\"2026-05-01\","
            + "\"end\":\"2026-05-02\",\"content\":\"<p>内容</p>\",\"maxCount\":10}";

    @Mock
    private ActivityService activityService;
    @Mock
    private AdminService adminService;
    @Mock
    private UserService userService;
    @InjectMocks
    private ActivityController activityController;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        JwtInterceptor interceptor = new JwtInterceptor();
        ReflectionTestUtils.setField(interceptor, "adminService", adminService);
        ReflectionTestUtils.setField(interceptor, "userService", userService);
        ReflectionTestUtils.setField(interceptor, "jwtProperties", JwtTestSupport.props());
        when(userService.selectById(7)).thenReturn(JwtTestSupport.user(7, 0));
        when(adminService.selectById(1)).thenReturn(JwtTestSupport.admin(1, 0));
        mockMvc = MockMvcBuilders.standaloneSetup(activityController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(interceptor)
                .build();
    }

    private void expectForbidden(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("403"));
    }

    // ---------- 写操作：普通用户一律 403（拦截器 + 服务层同口径） ----------

    @Test
    @DisplayName("POST /activity/add：普通用户被 403，Service 不被调用")
    void userCannotCreateActivity() throws Exception {
        expectForbidden(post("/activity/add").header(Constants.TOKEN, USER_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(ADD_BODY));
        verifyNoInteractions(activityService);
    }

    @Test
    @DisplayName("PUT /activity/update：普通用户被 403，Service 不被调用")
    void userCannotUpdateActivity() throws Exception {
        expectForbidden(put("/activity/update").header(Constants.TOKEN, USER_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(UPDATE_BODY));
        verifyNoInteractions(activityService);
    }

    @Test
    @DisplayName("DELETE /activity/delete/{id}：普通用户被 403，Service 不被调用")
    void userCannotDeleteActivity() throws Exception {
        expectForbidden(delete("/activity/delete/10").header(Constants.TOKEN, USER_TOKEN));
        verifyNoInteractions(activityService);
    }

    @Test
    @DisplayName("DELETE /activity/delete/batch：普通用户被 403，Service 不被调用")
    void userCannotBatchDeleteActivities() throws Exception {
        expectForbidden(delete("/activity/delete/batch").header(Constants.TOKEN, USER_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("[1,2]"));
        verifyNoInteractions(activityService);
    }

    @Test
    @DisplayName("POST /activity/add：未带 token 被 401，Service 不被调用")
    void anonymousCannotCreateActivity() throws Exception {
        mockMvc.perform(post("/activity/add").contentType(MediaType.APPLICATION_JSON).content(ADD_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("401"));
        verifyNoInteractions(activityService);
    }

    // ---------- 写操作：管理员放行到 Service ----------

    @Test
    @DisplayName("POST /activity/add：管理员可创建，返回 Service 生成的 id")
    void adminCanCreateActivity() throws Exception {
        when(activityService.add(any(ActivityAddDTO.class))).thenReturn(88);
        mockMvc.perform(post("/activity/add").header(Constants.TOKEN, ADMIN_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(ADD_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("200"))
                .andExpect(jsonPath("$.data").value(88));
        verify(activityService).add(any(ActivityAddDTO.class));
    }

    @Test
    @DisplayName("PUT /activity/update：管理员可修改")
    void adminCanUpdateActivity() throws Exception {
        when(activityService.updateById(any(ActivityUpdateDTO.class))).thenReturn(10);
        mockMvc.perform(put("/activity/update").header(Constants.TOKEN, ADMIN_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(UPDATE_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("200"))
                .andExpect(jsonPath("$.data").value(10));
        verify(activityService).updateById(any(ActivityUpdateDTO.class));
    }

    @Test
    @DisplayName("DELETE /activity/delete/{id}：管理员可删除")
    void adminCanDeleteActivity() throws Exception {
        mockMvc.perform(delete("/activity/delete/10").header(Constants.TOKEN, ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("200"));
        verify(activityService).deleteById(10);
    }

    @Test
    @DisplayName("DELETE /activity/delete/batch：管理员可批量删除")
    void adminCanBatchDeleteActivities() throws Exception {
        mockMvc.perform(delete("/activity/delete/batch").header(Constants.TOKEN, ADMIN_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("[1,2]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("200"));
        verify(activityService).deleteBatch(Arrays.asList(1, 2));
    }

    // ---------- 读操作与浏览量：普通用户仍可用（回归保护） ----------

    @Test
    @DisplayName("GET /activity/selectPage：普通用户可读（不再要求管理员）")
    void userCanReadActivityPage() throws Exception {
        when(activityService.selectPage(any(Activity.class), eq(1), eq(10)))
                .thenReturn(new PageInfo<>(Collections.emptyList()));
        mockMvc.perform(get("/activity/selectPage").param("pageNum", "1").param("pageSize", "10")
                        .header(Constants.TOKEN, USER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("200"));
        verify(activityService, times(1)).selectPage(any(Activity.class), eq(1), eq(10));
    }

    @Test
    @DisplayName("PUT /activity/updateReadCount/{id}：普通用户可上报浏览量")
    void userCanUpdateReadCount() throws Exception {
        mockMvc.perform(put("/activity/updateReadCount/5").header(Constants.TOKEN, USER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("200"));
        verify(activityService).updateReadCount(5);
    }
}
