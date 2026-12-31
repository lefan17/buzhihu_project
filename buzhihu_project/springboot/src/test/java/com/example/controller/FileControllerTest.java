package com.example.controller;

import com.example.common.enums.ResultCodeEnum;
import com.example.exception.CustomException;
import com.example.exception.GlobalExceptionHandler;
import com.example.support.JwtTestSupport;
import com.example.utils.AuthUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * FileController 切片测试（MockMvc standalone + 真实 GlobalExceptionHandler，上传目录注入 @TempDir，不写真实 files/）。
 * 验证点：登录/admin 权限；合法图片（png/jpg/gif/webp/bmp）上传成功并生成 UUID 文件名落盘；
 * 超过 20MB、非图片扩展名（含无扩展名）、伪造扩展名（魔数不匹配）、空文件被拒且不落盘；
 * 路径穿越文件名（../../x.png）被 UUID 重命名安全化；公开读取的路径穿越/缺失/成功；删除仅管理员。
 */
class FileControllerTest {

    private static final byte[] PNG = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
    private static final byte[] JPG = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'};
    private static final byte[] GIF = "GIF89a\u0001\u0000\u0001\u0000".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] BMP = new byte[]{'B', 'M', 0x3A, 0, 0, 0, 0, 0, 0, 0, 0x36, 0};
    private static final byte[] WEBP = new byte[]{'R', 'I', 'F', 'F', 0x24, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};

    @TempDir
    Path tempDir;

    private FileController controller;
    private AuthUtils authUtils;
    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        controller = new FileController();
        authUtils = mock(AuthUtils.class);
        ReflectionTestUtils.setField(controller, "authUtils", authUtils);
        ReflectionTestUtils.setField(controller, "uploadDirConfig", tempDir.toString());
        ReflectionTestUtils.setField(controller, "publicBaseUrl", "");
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private void loginAsUser() {
        when(authUtils.current()).thenReturn(JwtTestSupport.principal(7, "USER"));
    }

    private void loginAsAdmin() {
        when(authUtils.current()).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
    }

    private JsonNode upload(MockMultipartFile file) throws Exception {
        MvcResult result = mockMvc.perform(multipart("/files/upload").file(file))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MockMultipartFile image(String fieldName, String originalName, byte[] bytes) {
        return new MockMultipartFile(fieldName, originalName, "image/png", bytes);
    }

    private long fileCount() throws Exception {
        try (Stream<Path> s = Files.list(tempDir)) {
            return s.count();
        }
    }

    // ---------- 上传：成功路径 ----------

    @Test
    @DisplayName("upload：合法 png 小图——code=200，data=/files/<32位hex>.png，落盘内容与上传字节一致且不使用原始文件名")
    void uploadValidPngSucceeds() throws Exception {
        loginAsUser();

        JsonNode json = upload(image("file", "my-avatar.png", PNG));

        assertThat(json.get("code").asText()).isEqualTo("200");
        String url = json.get("data").asText();
        assertThat(url).matches("^/files/[0-9a-f]{32}\\.png$");
        String storedName = url.substring("/files/".length());
        assertThat(storedName).isNotEqualTo("my-avatar.png");
        Path stored = tempDir.resolve(storedName);
        assertThat(Files.exists(stored)).isTrue();
        assertThat(Files.readAllBytes(stored)).isEqualTo(PNG);
        assertThat(fileCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("upload：五种白名单格式（png/jpg/jpeg/gif/webp/bmp，含大写扩展名）魔数匹配时均成功")
    void uploadAllAllowedImageTypesSucceed() throws Exception {
        loginAsUser();
        String[][] cases = {
                {"a.png", "png"}, {"b.PNG", "png"}, {"c.jpg", "jpg"}, {"d.jpeg", "jpeg"},
                {"e.gif", "gif"}, {"f.webp", "webp"}, {"g.bmp", "bmp"}
        };
        byte[][] bytes = {PNG, PNG, JPG, JPG, GIF, WEBP, BMP};
        for (int i = 0; i < cases.length; i++) {
            JsonNode json = upload(image("file", cases[i][0], bytes[i]));
            assertThat(json.get("code").asText()).as("case %s", cases[i][0]).isEqualTo("200");
            String url = json.get("data").asText();
            String expectedExt = cases[i][1];
            assertThat(url).matches("^/files/[0-9a-f]{32}\\." + expectedExt + "$");
            assertThat(Files.exists(tempDir.resolve(url.substring("/files/".length())))).isTrue();
        }
        assertThat(fileCount()).isEqualTo(7L);
    }

    @Test
    @DisplayName("upload：配置 public-base-url 后返回绝对地址 <base>/files/<uuid>.png（末尾斜杠被归一）")
    void uploadUsesPublicBaseUrlWhenConfigured() throws Exception {
        loginAsUser();
        ReflectionTestUtils.setField(controller, "publicBaseUrl", "https://cdn.example.com/");

        JsonNode json = upload(image("file", "x.png", PNG));

        assertThat(json.get("code").asText()).isEqualTo("200");
        assertThat(json.get("data").asText()).matches("^https://cdn\\.example\\.com/files/[0-9a-f]{32}\\.png$");
    }

    @Test
    @DisplayName("upload：路径穿越文件名 ../../x.png 被重命名为随机 UUID.png 存入上传目录，目录外不产生文件")
    void uploadTraversalFilenameIsSanitizedByUuidRename() throws Exception {
        loginAsUser();
        Path outside = tempDir.getParent().resolve("x.png");
        Files.deleteIfExists(outside);

        JsonNode json = upload(image("file", "../../x.png", PNG));

        assertThat(json.get("code").asText()).isEqualTo("200");
        String url = json.get("data").asText();
        assertThat(url).matches("^/files/[0-9a-f]{32}\\.png$");
        assertThat(url).doesNotContain("..");
        assertThat(Files.exists(outside)).isFalse();
        assertThat(fileCount()).isEqualTo(1L);
    }

    // ---------- 上传：拒绝路径 ----------

    @Test
    @DisplayName("upload：超过 20MB 的文件被拒（code=400，msg=文件大小不能超过 20MB），不落盘")
    void uploadRejectsFileLargerThan20MB() throws Exception {
        loginAsUser();
        byte[] huge = new byte[20 * 1024 * 1024 + 1];
        System.arraycopy(PNG, 0, huge, 0, PNG.length);

        JsonNode json = upload(image("file", "huge.png", huge));

        assertThat(json.get("code").asText()).isEqualTo("400");
        assertThat(json.get("msg").asText()).isEqualTo("文件大小不能超过 20MB");
        assertThat(fileCount()).isZero();
    }

    @Test
    @DisplayName("upload：非图片扩展名（exe / html）被拒（code=400，msg=不支持的文件类型：<ext>），不落盘")
    void uploadRejectsNonImageExtension() throws Exception {
        loginAsUser();

        JsonNode exe = upload(image("file", "evil.exe", new byte[]{'M', 'Z', (byte) 0x90, 0x00, 0x03, 0x00}));
        assertThat(exe.get("code").asText()).isEqualTo("400");
        assertThat(exe.get("msg").asText()).isEqualTo("不支持的文件类型：exe");

        JsonNode html = upload(image("file", "xss.html", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8)));
        assertThat(html.get("code").asText()).isEqualTo("400");
        assertThat(html.get("msg").asText()).isEqualTo("不支持的文件类型：html");
        assertThat(fileCount()).isZero();
    }

    @Test
    @DisplayName("upload：无扩展名文件被拒（扩展名取整个文件名），不落盘")
    void uploadRejectsFileWithoutExtension() throws Exception {
        loginAsUser();

        JsonNode json = upload(image("file", "noext", PNG));

        assertThat(json.get("code").asText()).isEqualTo("400");
        assertThat(json.get("msg").asText()).isEqualTo("不支持的文件类型：noext");
        assertThat(fileCount()).isZero();
    }

    @Test
    @DisplayName("upload：扩展名为 png 但内容为文本（伪造扩展名）被拒（msg=文件内容与图片扩展名不匹配）")
    void uploadRejectsFakePngWithPlainTextContent() throws Exception {
        loginAsUser();

        JsonNode json = upload(image("file", "fake.png", "this is not an image, just text content".getBytes(StandardCharsets.UTF_8)));

        assertThat(json.get("code").asText()).isEqualTo("400");
        assertThat(json.get("msg").asText()).isEqualTo("文件内容与图片扩展名不匹配");
        assertThat(fileCount()).isZero();
    }

    @Test
    @DisplayName("upload：真实 JPEG 字节改名 .png / 截断文件头均因魔数不匹配被拒")
    void uploadRejectsMismatchedMagic() throws Exception {
        loginAsUser();

        JsonNode jpgAsPng = upload(image("file", "photo.png", JPG));
        assertThat(jpgAsPng.get("code").asText()).isEqualTo("400");
        assertThat(jpgAsPng.get("msg").asText()).isEqualTo("文件内容与图片扩展名不匹配");

        JsonNode truncated = upload(image("file", "short.png", new byte[]{(byte) 0x89, 'P'}));
        assertThat(truncated.get("code").asText()).isEqualTo("400");
        assertThat(truncated.get("msg").asText()).isEqualTo("文件内容与图片扩展名不匹配");
        assertThat(fileCount()).isZero();
    }

    @Test
    @DisplayName("upload：空文件被拒（msg=文件不能为空），不落盘")
    void uploadRejectsEmptyFile() throws Exception {
        loginAsUser();

        JsonNode json = upload(image("file", "empty.png", new byte[0]));

        assertThat(json.get("code").asText()).isEqualTo("400");
        assertThat(json.get("msg").asText()).isEqualTo("文件不能为空");
        assertThat(fileCount()).isZero();
    }

    @Test
    @DisplayName("upload：缺少文件参数（file=null）被拒（msg=文件不能为空）")
    void uploadRejectsNullFile() {
        loginAsUser();

        assertThatThrownBy(() -> controller.upload(null))
                .isInstanceOf(CustomException.class)
                .satisfies(e -> {
                    CustomException ce = (CustomException) e;
                    assertThat(ce.getCode()).isEqualTo("400");
                    assertThat(ce.getMsg()).isEqualTo("文件不能为空");
                });
    }

    @Test
    @DisplayName("upload：未登录（当前账号为空）被拒 401 无效的token，不落盘")
    void uploadRequiresLogin() throws Exception {
        when(authUtils.current()).thenReturn(JwtTestSupport.anonymous());

        JsonNode json = upload(image("file", "a.png", PNG));

        assertThat(json.get("code").asText()).isEqualTo("401");
        assertThat(json.get("msg").asText()).isEqualTo("无效的token");
        assertThat(fileCount()).isZero();
    }

    @Test
    @DisplayName("upload：token 校验失败（AuthUtils 抛 401）透传统一错误码，不落盘")
    void uploadPropagatesTokenCheckError() throws Exception {
        when(authUtils.current()).thenThrow(new CustomException(ResultCodeEnum.TOKEN_CHECK_ERROR));

        JsonNode json = upload(image("file", "a.png", PNG));

        assertThat(json.get("code").asText()).isEqualTo("401");
        assertThat(json.get("msg").asText()).isEqualTo("token验证失败，请重新登录");
        assertThat(fileCount()).isZero();
    }

    // ---------- 富文本上传 ----------

    @Test
    @DisplayName("editorUpload：合法 png 返回 Dict{errno=0, data=[{url:/files/<uuid>.png}]} 并落盘")
    void editorUploadValidImageReturnsErrnoZero() throws Exception {
        loginAsUser();

        MvcResult result = mockMvc.perform(multipart("/files/editor/upload").file(image("file", "e.png", PNG)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errno").value(0))
                .andExpect(jsonPath("$.data[0].url").value(org.hamcrest.Matchers.matchesPattern("^/files/[0-9a-f]{32}\\.png$")))
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        String storedName = json.get("data").get(0).get("url").asText().substring("/files/".length());
        assertThat(Files.exists(tempDir.resolve(storedName))).isTrue();
        assertThat(Files.readAllBytes(tempDir.resolve(storedName))).isEqualTo(PNG);
    }

    @Test
    @DisplayName("editorUpload：伪造 png 返回 Dict{errno=1, message=文件内容与图片扩展名不匹配}，不落盘")
    void editorUploadInvalidImageReturnsErrnoOne() throws Exception {
        loginAsUser();

        mockMvc.perform(multipart("/files/editor/upload").file(image("file", "fake.png", "plain text".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errno").value(1))
                .andExpect(jsonPath("$.message").value("文件内容与图片扩展名不匹配"));
        assertThat(fileCount()).isZero();
    }

    @Test
    @DisplayName("editorUpload：未登录返回统一 Result 401（requireLogin 先于校验）")
    void editorUploadRequiresLogin() throws Exception {
        when(authUtils.current()).thenReturn(JwtTestSupport.anonymous());

        mockMvc.perform(multipart("/files/editor/upload").file(image("file", "a.png", PNG)))
                .andExpect(jsonPath("$.code").value("401"))
                .andExpect(jsonPath("$.msg").value("无效的token"));
        assertThat(fileCount()).isZero();
    }

    // ---------- 公开读取 /files/{flag} ----------

    @Test
    @DisplayName("avatarPath：已存在 png 公开读取成功——inline Content-Disposition、image/png、响应字节与原文件一致")
    void avatarPathServesExistingImage() throws Exception {
        Files.write(tempDir.resolve("abc.png"), PNG);

        MvcResult result = mockMvc.perform(get("/files/abc.png"))
                .andExpect(status().isOk())
                .andReturn();

        MockHttpServletResponse response = result.getResponse();
        assertThat(response.getHeader("Content-Disposition")).startsWith("inline;filename=").contains("abc.png");
        assertThat(response.getContentType()).isEqualTo("image/png");
        assertThat(response.getContentAsByteArray()).isEqualTo(PNG);
    }

    @Test
    @DisplayName("avatarPath：文件不存在返回 404")
    void avatarPathMissingFileReturns404() throws Exception {
        mockMvc.perform(get("/files/missing.png"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("avatarPath：flag=../secret.txt 路径穿越被拒，返回 400 且不泄露目录外文件内容")
    void avatarPathRejectsPathTraversal() throws Exception {
        Path parent = tempDir.getParent();
        Files.write(parent.resolve("backend-test-secret.txt"), "SECRET".getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.avatarPath("../backend-test-secret.txt", response);

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).isEmpty();
    }

    @Test
    @DisplayName("avatarPath：绝对路径 / Windows 反斜杠穿越（..\\secret）均被拒 400")
    void avatarPathRejectsAbsoluteAndBackslashTraversal() throws Exception {
        Path parent = tempDir.getParent();
        Path secret = parent.resolve("backend-test-secret2.txt");
        Files.write(secret, "SECRET2".getBytes(StandardCharsets.UTF_8));

        MockHttpServletResponse absolute = new MockHttpServletResponse();
        controller.avatarPath(secret.toAbsolutePath().toString(), absolute);
        assertThat(absolute.getStatus()).isEqualTo(400);

        MockHttpServletResponse backslash = new MockHttpServletResponse();
        controller.avatarPath("..\\backend-test-secret2.txt", backslash);
        assertThat(backslash.getStatus()).isEqualTo(400);
    }

    // ---------- 删除文件：仅管理员 ----------

    @Test
    @DisplayName("delFile：普通用户删除文件被拒 403 无权限操作，文件保留")
    void delFileRejectsNonAdmin() throws Exception {
        loginAsUser();
        Files.write(tempDir.resolve("abc.png"), PNG);

        mockMvc.perform(delete("/files/abc.png"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("403"))
                .andExpect(jsonPath("$.msg").value("无权限操作"));
        assertThat(Files.exists(tempDir.resolve("abc.png"))).isTrue();
    }

    @Test
    @DisplayName("delFile：管理员删除文件成功（code=200）且文件从磁盘移除")
    void delFileAdminDeletesFile() throws Exception {
        loginAsAdmin();
        Files.write(tempDir.resolve("abc.png"), PNG);

        mockMvc.perform(delete("/files/abc.png"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("200"));

        assertThat(Files.exists(tempDir.resolve("abc.png"))).isFalse();
    }

    @Test
    @DisplayName("delFile：管理员传入穿越路径 ../x 被拒 400，目录外文件不被删除")
    void delFileRejectsTraversal() throws Exception {
        loginAsAdmin();
        Path outside = tempDir.getParent().resolve("backend-test-keep.txt");
        Files.write(outside, "KEEP".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> controller.delFile("../backend-test-keep.txt"))
                .isInstanceOf(CustomException.class)
                .satisfies(e -> {
                    CustomException ce = (CustomException) e;
                    assertThat(ce.getCode()).isEqualTo("400");
                    assertThat(ce.getMsg()).isEqualTo("参数异常");
                });
        assertThat(Files.exists(outside)).isTrue();
        Files.deleteIfExists(outside);
    }

    @Test
    @DisplayName("upload：上传目录末尾无斜杠也能正确落盘（uploadDir 内部归一化）")
    void uploadNormalizesUploadDirWithoutTrailingSlash() throws Exception {
        loginAsUser();
        ReflectionTestUtils.setField(controller, "uploadDirConfig", tempDir.toString());

        JsonNode json = upload(image("file", "a.png", PNG));

        assertThat(json.get("code").asText()).isEqualTo("200");
        String[] listed = tempDir.toFile().list();
        assertThat(Arrays.asList(listed)).hasSize(1);
    }
}
