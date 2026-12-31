package com.example.entity;

import com.example.common.Result;
import com.example.support.JwtTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Account / Result 序列化安全测试（Jackson）。
 * 验证点：password 与 tokenVersion 标注 WRITE_ONLY——序列化输出（含包装在 Result.success(data) 中）永不含密码明文/哈希与 tokenVersion；
 * 反序列化仍可接收 password / tokenVersion 以支持登录与改密；新密码字段不会因登录响应被意外回显。
 */
class AccountSerializationTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    @DisplayName("Account 序列化：不输出 password/tokenVersion，但保留 username/role/token 等普通字段")
    void accountSerializationHidesPasswordAndTokenVersion() throws Exception {
        Account account = new Account();
        account.setId(5);
        account.setUsername("alice");
        account.setName("爱丽丝");
        account.setPassword("PlainSecret123");
        account.setRole("USER");
        account.setToken("signed.jwt.token");
        account.setStatus("0");
        account.setTokenVersion(7);

        String json = mapper.writeValueAsString(account);
        JsonNode node = mapper.readTree(json);

        assertThat(json).doesNotContain("password").doesNotContain("PlainSecret123");
        assertThat(json).doesNotContain("tokenVersion");
        assertThat(node.path("username").asText()).isEqualTo("alice");
        assertThat(node.path("role").asText()).isEqualTo("USER");
        assertThat(node.path("token").asText()).isEqualTo("signed.jwt.token");
    }

    @Test
    @DisplayName("User 序列化：password 与 tokenVersion 同样不输出")
    void userSerializationHidesSensitiveFields() throws Exception {
        User user = JwtTestSupport.user(5, 3);
        user.setPassword("$2a$10$abcdefghijklmnopqrstuvwxyz012345678901234567890123456");
        user.setEmail("a@b.com");

        String json = mapper.writeValueAsString(user);

        assertThat(json).doesNotContain("password").doesNotContain("$2a$10$").doesNotContain("tokenVersion");
        assertThat(json).contains("\"username\":\"user5\"").contains("\"email\":\"a@b.com\"");
    }

    @Test
    @DisplayName("Admin 序列化：password 与 tokenVersion 不输出")
    void adminSerializationHidesSensitiveFields() throws Exception {
        Admin admin = JwtTestSupport.admin(1, 2);
        admin.setPassword("AdminSecret123");

        String json = mapper.writeValueAsString(admin);

        assertThat(json).doesNotContain("password").doesNotContain("AdminSecret123").doesNotContain("tokenVersion");
        assertThat(json).contains("\"role\":\"ADMIN\"");
    }

    @Test
    @DisplayName("Result.success(account)：登录返回体的 data 中不包含 password 与 tokenVersion")
    void resultWithAccountDataHidesSensitiveFields() throws Exception {
        User user = JwtTestSupport.user(5, 3);
        user.setPassword("SecretPass123");
        user.setToken("issued-token");

        String json = mapper.writeValueAsString(Result.success(user));
        JsonNode root = mapper.readTree(json);

        assertThat(root.path("code").asText()).isEqualTo("200");
        assertThat(root.path("msg").asText()).isEqualTo("成功");
        assertThat(root.path("data").path("token").asText()).isEqualTo("issued-token");
        assertThat(root.path("data").has("password")).isFalse();
        assertThat(root.path("data").has("tokenVersion")).isFalse();
        assertThat(json).doesNotContain("SecretPass123");
    }

    @Test
    @DisplayName("Account 反序列化：请求体中的 password 与 tokenVersion 仍能写入（支持登录与 token 签发）")
    void accountDeserializationAcceptsWriteOnlyFields() throws Exception {
        Account account = mapper.readValue(
                "{\"username\":\"alice\",\"password\":\"Abc12345\",\"tokenVersion\":3,\"role\":\"USER\"}", Account.class);

        assertThat(account.getUsername()).isEqualTo("alice");
        assertThat(account.getPassword()).isEqualTo("Abc12345");
        assertThat(account.getTokenVersion()).isEqualTo(3);
        assertThat(account.getRole()).isEqualTo("USER");
    }

    @Test
    @DisplayName("Result：success()/error() 默认 code/msg 与 ResultCodeEnum 一致")
    void resultFactoryDefaults() {
        Result ok = Result.success();
        assertThat(ok.getCode()).isEqualTo("200");
        assertThat(ok.getMsg()).isEqualTo("成功");
        assertThat(ok.getData()).isNull();

        Result err = Result.error();
        assertThat(err.getCode()).isEqualTo("500");
        assertThat(err.getMsg()).isEqualTo("系统异常");

        Result custom = Result.error("400", "自定义错误");
        assertThat(custom.getCode()).isEqualTo("400");
        assertThat(custom.getMsg()).isEqualTo("自定义错误");
        assertThat(custom.getData()).isNull();

        Result data = Result.success("payload");
        assertThat(data.getCode()).isEqualTo("200");
        assertThat(data.getData()).isEqualTo("payload");
    }
}
