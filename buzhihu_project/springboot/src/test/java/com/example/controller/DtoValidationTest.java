package com.example.controller;

import com.example.dto.ActivityAddDTO;
import com.example.dto.ActivityUpdateDTO;
import com.example.dto.BlogAddDTO;
import com.example.dto.BlogUpdateDTO;
import com.example.dto.CommentAddDTO;
import com.example.dto.CommentUpdateDTO;
import com.example.dto.RegisterDTO;
import com.example.exception.GlobalExceptionHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.hamcrest.Matchers.oneOf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * DTO jakarta.validation 参数校验切片测试（MockMvc standalone + 真实 Hibernate Validator + GlobalExceptionHandler）。
 * 验证点：RegisterDTO / CommentAddDTO / CommentUpdateDTO / ActivityAddDTO / ActivityUpdateDTO /
 * BlogAddDTO / BlogUpdateDTO 的必填、长度、范围、格式约束生效，且校验失败统一转为 Result{code=400,msg=约束文案}；
 * 合法 JSON 可通过校验；非法 JSON 转 “请求体格式错误”。
 */
class DtoValidationTest {

    private static LocalValidatorFactoryBean validator;
    private static MockMvc mockMvc;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 探测控制器：使用生产 DTO 与 @Valid，模仿真实 Controller 的参数绑定与校验入口 */
    @RestController
    static class ValidationProbeController {
        @PostMapping("/probe/register")
        public String register(@Valid @RequestBody RegisterDTO dto) { return "ok"; }

        @PostMapping("/probe/comment/add")
        public String commentAdd(@Valid @RequestBody CommentAddDTO dto) { return "ok"; }

        @PostMapping("/probe/comment/update")
        public String commentUpdate(@Valid @RequestBody CommentUpdateDTO dto) { return "ok"; }

        @PostMapping("/probe/activity/add")
        public String activityAdd(@Valid @RequestBody ActivityAddDTO dto) { return "ok"; }

        @PostMapping("/probe/activity/update")
        public String activityUpdate(@Valid @RequestBody ActivityUpdateDTO dto) { return "ok"; }

        @PostMapping("/probe/blog/add")
        public String blogAdd(@Valid @RequestBody BlogAddDTO dto) { return "ok"; }

        @PostMapping("/probe/blog/update")
        public String blogUpdate(@Valid @RequestBody BlogUpdateDTO dto) { return "ok"; }
    }

    @BeforeAll
    static void initMvc() {
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(new ValidationProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @AfterAll
    static void closeValidator() {
        if (validator != null) {
            validator.close();
        }
    }

    private ResultActions postJson(String uri, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post(uri).contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(body)))
                .andExpect(status().isOk());
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    // ---------- RegisterDTO ----------

    @Test
    @DisplayName("RegisterDTO：合法用户名+强密码通过校验")
    void registerValidPasses() throws Exception {
        postJson("/probe/register", map("username", "alice_01", "password", "Abc12345"))
                .andExpect(content().string("ok"));
    }

    @Test
    @DisplayName("RegisterDTO：用户名为 null 被拒（用户名不能为空）；格式非法（ab / 含中文）被拒（用户名须为3-20位字母、数字或下划线）")
    void registerRejectsInvalidUsername() throws Exception {
        postJson("/probe/register", map("username", null, "password", "Abc12345"))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("用户名不能为空"));
        postJson("/probe/register", map("username", "ab", "password", "Abc12345"))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("用户名须为3-20位字母、数字或下划线"));
        postJson("/probe/register", map("username", "中文用户", "password", "Abc12345"))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("用户名须为3-20位字母、数字或下划线"));
    }

    @Test
    @DisplayName("RegisterDTO：8 位纯字母密码被拒（密码必须同时包含字母和数字）；超 32 位被拒（code=400）")
    void registerRejectsWeakOrOverlongPassword() throws Exception {
        postJson("/probe/register", map("username", "alice_01", "password", "abcdefgh"))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("密码必须同时包含字母和数字"));

        postJson("/probe/register", map("username", "alice_01", "password", "a".repeat(32) + "1"))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value(oneOf("密码长度须为8-32位", "密码必须同时包含字母和数字")));
    }

    // ---------- CommentAddDTO / CommentUpdateDTO ----------

    @Test
    @DisplayName("CommentAddDTO：合法评论（博客根评论、pid 为空）通过校验")
    void commentAddValidPasses() throws Exception {
        postJson("/probe/comment/add", map("content", "写得好", "fid", 1, "module", "博客"))
                .andExpect(content().string("ok"));
    }

    @Test
    @DisplayName("CommentAddDTO：content 为空串被拒（评论内容不能为空）；1001 字符被拒（评论内容不能超过1000个字符）")
    void commentAddRejectsBlankOrOverlongContent() throws Exception {
        postJson("/probe/comment/add", map("content", "", "fid", 1, "module", "博客"))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("评论内容不能为空"));

        postJson("/probe/comment/add", map("content", "a".repeat(1001), "fid", 1, "module", "博客"))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("评论内容不能超过1000个字符"));
    }

    @Test
    @DisplayName("CommentAddDTO：fid 缺失/为 0、module 非 博客|活动、pid 为 -1 分别被拒并返回对应文案")
    void commentAddRejectsInvalidTargetModuleAndParent() throws Exception {
        postJson("/probe/comment/add", map("content", "x", "module", "博客"))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("评论对象不能为空"));

        postJson("/probe/comment/add", map("content", "x", "fid", 0, "module", "博客"))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("评论对象ID不合法"));

        postJson("/probe/comment/add", map("content", "x", "fid", 1, "module", "用户"))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("评论模块仅支持博客或活动"));

        postJson("/probe/comment/add", map("content", "x", "fid", 1, "module", "活动", "pid", -1))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("父评论ID不合法"));
    }

    @Test
    @DisplayName("CommentUpdateDTO：id 缺失被拒（评论ID不能为空）；content 超 1000 字符被拒")
    void commentUpdateValidation() throws Exception {
        postJson("/probe/comment/update", map("content", "更新内容"))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("评论ID不能为空"));

        postJson("/probe/comment/update", map("id", 1, "content", "a".repeat(1001)))
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("评论内容不能超过1000个字符"));
    }

    // ---------- ActivityAddDTO / ActivityUpdateDTO ----------

    private Map<String, Object> validActivity() {
        return map("name", "周末读书会", "start", "2026-01-01", "end", "2026-01-02", "maxCount", 10);
    }

    @Test
    @DisplayName("ActivityAddDTO：合法字段通过校验（name/start/end/maxCount 齐全）")
    void activityAddValidPasses() throws Exception {
        postJson("/probe/activity/add", validActivity()).andExpect(content().string("ok"));
    }

    @Test
    @DisplayName("ActivityAddDTO：name 缺失/超 255 字符被拒")
    void activityAddRejectsName() throws Exception {
        Map<String, Object> noName = validActivity();
        noName.put("name", null);
        postJson("/probe/activity/add", noName)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("活动名称不能为空"));

        Map<String, Object> longName = validActivity();
        longName.put("name", "活".repeat(256));
        postJson("/probe/activity/add", longName)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("活动名称不能超过255个字符"));
    }

    @Test
    @DisplayName("ActivityAddDTO：start 非 yyyy-MM-dd 被拒（开始日期格式须为yyyy-MM-dd）；end 缺失被拒（结束日期不能为空）")
    void activityAddRejectsDateFormat() throws Exception {
        Map<String, Object> badStart = validActivity();
        badStart.put("start", "2026/01/01");
        postJson("/probe/activity/add", badStart)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("开始日期格式须为yyyy-MM-dd"));

        Map<String, Object> noEnd = validActivity();
        noEnd.put("end", null);
        postJson("/probe/activity/add", noEnd)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("结束日期不能为空"));
    }

    @Test
    @DisplayName("ActivityAddDTO：maxCount 缺失/为 -1/为 100001 分别被拒（非空、>=0、<=100000）")
    void activityAddRejectsMaxCountOutOfRange() throws Exception {
        Map<String, Object> nullMax = validActivity();
        nullMax.put("maxCount", null);
        postJson("/probe/activity/add", nullMax)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("报名人数上限不能为空"));

        Map<String, Object> negative = validActivity();
        negative.put("maxCount", -1);
        postJson("/probe/activity/add", negative)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("报名人数上限不能小于0"));

        Map<String, Object> tooLarge = validActivity();
        tooLarge.put("maxCount", 100001);
        postJson("/probe/activity/add", tooLarge)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("报名人数上限不能超过100000"));
    }

    @Test
    @DisplayName("ActivityUpdateDTO：id 缺失被拒（活动ID不能为空），并继承父类校验（name 缺失被拒）")
    void activityUpdateValidation() throws Exception {
        Map<String, Object> noId = validActivity();
        postJson("/probe/activity/update", noId)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("活动ID不能为空"));

        Map<String, Object> withId = validActivity();
        withId.put("id", 1);
        withId.put("name", null);
        postJson("/probe/activity/update", withId)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("活动名称不能为空"));
    }

    // ---------- BlogAddDTO / BlogUpdateDTO ----------

    private Map<String, Object> validBlog() {
        return map("title", "我的博客", "content", "<p>正文</p>", "categoryId", 1);
    }

    @Test
    @DisplayName("BlogAddDTO：合法博客通过校验")
    void blogAddValidPasses() throws Exception {
        postJson("/probe/blog/add", validBlog()).andExpect(content().string("ok"));
    }

    @Test
    @DisplayName("BlogAddDTO：title 缺失/超 255 字符、content 缺失、categoryId 缺失分别被拒")
    void blogAddRejectsRequiredAndLength() throws Exception {
        Map<String, Object> noTitle = validBlog();
        noTitle.put("title", null);
        postJson("/probe/blog/add", noTitle)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("标题不能为空"));

        Map<String, Object> longTitle = validBlog();
        longTitle.put("title", "标".repeat(256));
        postJson("/probe/blog/add", longTitle)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("标题不能超过255个字符"));

        Map<String, Object> noContent = validBlog();
        noContent.put("content", null);
        postJson("/probe/blog/add", noContent)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("内容不能为空"));

        Map<String, Object> noCategory = validBlog();
        noCategory.put("categoryId", null);
        postJson("/probe/blog/add", noCategory)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("分类不能为空"));
    }

    @Test
    @DisplayName("BlogAddDTO：tags 超 255 字符被拒（标签不能超过255个字符）")
    void blogAddRejectsOverlongTags() throws Exception {
        Map<String, Object> longTags = validBlog();
        longTags.put("tags", "[\"" + "t".repeat(260) + "\"]");
        postJson("/probe/blog/add", longTags)
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("标签不能超过255个字符"));
    }

    @Test
    @DisplayName("BlogUpdateDTO：id 缺失被拒（博客ID不能为空）；合法时通过")
    void blogUpdateValidation() throws Exception {
        postJson("/probe/blog/update", validBlog())
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("博客ID不能为空"));

        Map<String, Object> withId = validBlog();
        withId.put("id", 1);
        postJson("/probe/blog/update", withId).andExpect(content().string("ok"));
    }

    @Test
    @DisplayName("非法 JSON 请求体：统一返回 code=400 msg=请求体格式错误")
    void malformedJsonBodyReturns400() throws Exception {
        mockMvc.perform(post("/probe/blog/add").contentType(MediaType.APPLICATION_JSON).content("{not-json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.msg").value("请求体格式错误"));
    }
}
