package com.example.controller;

import com.example.mapper.ActivityMapper;
import com.example.mapper.ActivitySignMapper;
import com.example.mapper.AdminMapper;
import com.example.mapper.BlogMapper;
import com.example.mapper.CategoryMapper;
import com.example.mapper.CollectMapper;
import com.example.mapper.CommentMapper;
import com.example.mapper.DashboardMapper;
import com.example.mapper.FollowMapper;
import com.example.mapper.LikesMapper;
import com.example.mapper.NoticeMapper;
import com.example.mapper.NotificationMapper;
import com.example.mapper.ReportMapper;
import com.example.mapper.UserMapper;
import com.example.service.AdminService;
import com.example.service.UserService;
import com.example.support.JwtTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebConfig 拦截器注册规则 + JwtInterceptor 的 @WebMvcTest 切片测试（不连接数据库，不启动 MySQL）。
 * 用测试专用 DummyController 承接请求，真实验证 WebConfig 的 addPathPatterns/excludePathPatterns
 * 以及 JwtInterceptor 与 GlobalExceptionHandler 的接线：
 * 白名单（/login、/register、/files/**、前台只读接口）无 token 直接放行且不查库；
 * 受保护接口无 token/坏 token → 401；普通用户访问管理员接口 → 403；放行 → 200。
 */
@WebMvcTest(controllers = JwtWebConfigSliceTest.DummyController.class,
        properties = "jwt.secret=" + JwtTestSupport.SECRET)
@EnableConfigurationProperties(com.example.common.config.JwtProperties.class)
@Import(JwtWebConfigSliceTest.DummyController.class)
class JwtWebConfigSliceTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AdminService adminService;

    @MockitoBean
    private UserService userService;

    // 主类上的 @MapperScan 会把全部 MyBatis Mapper 注册进切片上下文，但 @WebMvcTest 不装配 SqlSessionFactory。
    // 用 @MockitoBean 覆盖这些 Mapper 定义，使切片只保留 Web 层（拦截器/异常处理/消息转换）而无须连接数据库。
    @MockitoBean
    private ActivityMapper activityMapper;
    @MockitoBean
    private ActivitySignMapper activitySignMapper;
    @MockitoBean
    private AdminMapper adminMapper;
    @MockitoBean
    private BlogMapper blogMapper;
    @MockitoBean
    private CategoryMapper categoryMapper;
    @MockitoBean
    private CollectMapper collectMapper;
    @MockitoBean
    private CommentMapper commentMapper;
    @MockitoBean
    private DashboardMapper dashboardMapper;
    @MockitoBean
    private FollowMapper followMapper;
    @MockitoBean
    private LikesMapper likesMapper;
    @MockitoBean
    private NoticeMapper noticeMapper;
    @MockitoBean
    private NotificationMapper notificationMapper;
    @MockitoBean
    private ReportMapper reportMapper;
    @MockitoBean
    private UserMapper userMapper;

    /** 测试专用控制器（位于 com.example.controller 包内，使 GlobalExceptionHandler 的 basePackages 生效） */
    @RestController
    static class DummyController {

        @RequestMapping({"/", "/login", "/register", "/notice/selectAll", "/category/selectAll",
                "/blog/selectPage", "/blog/selectTop", "/comment/selectForUser", "/comment/selectCount", "/follow/count"})
        public String open() {
            return "public-ok";
        }

        @RequestMapping("/files/{flag}")
        public String files(@PathVariable String flag) {
            return "public-ok";
        }

        @RequestMapping("/blog/selectById/{id}")
        public String blogById(@PathVariable String id) {
            return "public-ok";
        }

        @RequestMapping("/blog/selectRecommend/{id}")
        public String blogRecommend(@PathVariable String id) {
            return "public-ok";
        }

        @RequestMapping("/activity/selectPage")
        public String activityPage() {
            return "public-ok";
        }

        @RequestMapping("/activity/selectTop")
        public String activityTop() {
            return "public-ok";
        }

        @RequestMapping("/activity/selectById/{id}")
        public String activityById(@PathVariable String id) {
            return "public-ok";
        }

        @RequestMapping("/user/publicInfo/{id}")
        public String userPublicInfo(@PathVariable String id) {
            return "public-ok";
        }

        @RequestMapping("/blog/updateReadCount/{id}")
        public String blogReadCount(@PathVariable String id) {
            return "public-ok";
        }

        @RequestMapping("/activity/updateReadCount/{id}")
        public String activityReadCount(@PathVariable String id) {
            return "public-ok";
        }

        @RequestMapping({"/admin/selectAll", "/user/selectAll", "/dashboard/stats", "/comment/selectPage",
                "/report/handle"})
        public String adminOnly() {
            return "secure-ok";
        }

        @RequestMapping("/user/delete/{id}")
        public String userDelete(@PathVariable String id) {
            return "secure-ok";
        }

        @RequestMapping({"/user/update", "/comment/add", "/blog/add", "/report/add", "/report/myReports",
                "/activitySign/add", "/activitySign/selectPage"})
        public String authenticated() {
            return "secure-ok";
        }
    }

    @Test
    @DisplayName("白名单：/ 与前台只读 GET 接口无 token 直接放行，返回 200 public-ok 且不触达任何用户查询")
    void whitelistedReadEndpointsPassWithoutToken() throws Exception {
        String[] uris = {
                "/", "/notice/selectAll", "/category/selectAll", "/blog/selectPage", "/blog/selectTop",
                "/blog/selectById/1", "/blog/selectRecommend/1", "/activity/selectPage", "/activity/selectTop",
                "/activity/selectById/1", "/activity/updateReadCount/1", "/comment/selectForUser", "/comment/selectCount",
                "/user/publicInfo/1", "/follow/count", "/files/avatar.png"
        };
        for (String uri : uris) {
            mockMvc.perform(get(uri))
                    .andExpect(status().isOk())
                    .andExpect(content().string("public-ok"));
        }
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("白名单：/login 与 /register 的 POST 无 token 放行（不被拦截器拦截）")
    void whitelistedLoginAndRegisterPostPassWithoutToken() throws Exception {
        mockMvc.perform(post("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string("public-ok"));
        mockMvc.perform(post("/register"))
                .andExpect(status().isOk())
                .andExpect(content().string("public-ok"));
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("白名单：PUT /blog/updateReadCount/{id} 与 PUT /activity/updateReadCount/{id} 无 token 放行")
    void whitelistedUpdateReadCountPutPassesWithoutToken() throws Exception {
        mockMvc.perform(put("/blog/updateReadCount/1"))
                .andExpect(status().isOk())
                .andExpect(content().string("public-ok"));
        mockMvc.perform(put("/activity/updateReadCount/1"))
                .andExpect(status().isOk())
                .andExpect(content().string("public-ok"));
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("受保护接口无 token：返回统一 Result 401“无效的token”")
    void protectedEndpointWithoutTokenReturns401() throws Exception {
        mockMvc.perform(get("/admin/selectAll"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("401"))
                .andExpect(jsonPath("$.msg").value("无效的token"));
        mockMvc.perform(post("/blog/add"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("401"));
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("受保护接口坏 token（错误密钥）：401“token验证失败，请重新登录”且不查库")
    void protectedEndpointWithBadTokenReturns401() throws Exception {
        mockMvc.perform(get("/admin/selectAll").header("token", JwtTestSupport.wrongSecretToken("1-ADMIN", 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("401"))
                .andExpect(jsonPath("$.msg").value("token验证失败，请重新登录"));
        verifyNoInteractions(adminService, userService);
    }

    @Test
    @DisplayName("普通用户 token 访问管理员接口：403“无权限操作”")
    void userTokenOnAdminEndpointReturns403() throws Exception {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));

        mockMvc.perform(get("/admin/selectAll").header("token", JwtTestSupport.token("5-USER", 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("403"))
                .andExpect(jsonPath("$.msg").value("无权限操作"));
        mockMvc.perform(get("/dashboard/stats").header("token", JwtTestSupport.token("5-USER", 0)))
                .andExpect(jsonPath("$.code").value("403"));
        verifyNoInteractions(adminService);
    }

    @Test
    @DisplayName("管理员 token 访问管理员接口：放行 200 secure-ok")
    void adminTokenOnAdminEndpointPasses() throws Exception {
        when(adminService.selectById(1)).thenReturn(JwtTestSupport.admin(1, 0));

        mockMvc.perform(get("/admin/selectAll").header("token", JwtTestSupport.token("1-ADMIN", 0)))
                .andExpect(status().isOk())
                .andExpect(content().string("secure-ok"));
        verifyNoInteractions(userService);
    }

    @Test
    @DisplayName("普通用户 token 访问普通业务写接口：放行 200 secure-ok")
    void userTokenOnUserEndpointsPasses() throws Exception {
        when(userService.selectById(5)).thenReturn(JwtTestSupport.user(5, 0));
        String token = JwtTestSupport.token("5-USER", 0);

        mockMvc.perform(post("/blog/add").header("token", token))
                .andExpect(status().isOk())
                .andExpect(content().string("secure-ok"));
        mockMvc.perform(put("/user/update").header("token", token))
                .andExpect(content().string("secure-ok"));
        mockMvc.perform(get("/report/myReports").header("token", token))
                .andExpect(content().string("secure-ok"));
        mockMvc.perform(post("/activitySign/add").header("token", token))
                .andExpect(content().string("secure-ok"));
    }

    @Test
    @DisplayName("封禁用户 token 访问受保护接口：5007 账号已被封禁")
    void bannedUserTokenReturns5007() throws Exception {
        com.example.entity.User banned = JwtTestSupport.user(5, 0);
        banned.setStatus("1");
        when(userService.selectById(5)).thenReturn(banned);

        mockMvc.perform(post("/blog/add").header("token", JwtTestSupport.token("5-USER", 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("5007"))
                .andExpect(jsonPath("$.msg").value("账号已被封禁，请联系管理员"));
    }
}
