package com.example.exception;

import com.example.common.Result;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * GlobalExceptionHandler 单元测试（直接调用 @ExceptionHandler 方法，验证统一 Result 响应结构）。
 * 验证点：业务异常按 code/msg 透传；参数校验/绑定/类型/缺参/缺文件/超大文件统一转 code=400 与中文提示；
 * 非预期异常统一转 500 系统异常且不泄露内部异常信息。
 */
class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler handler;
    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        request = new MockHttpServletRequest();
    }

    @Test
    @DisplayName("customError：CustomException 原样返回 code 与 msg")
    void customExceptionPassesThrough() {
        Result r = handler.customError(request, new CustomException("400", "文件大小不能超过 20MB"));

        assertThat(r.getCode()).isEqualTo("400");
        assertThat(r.getMsg()).isEqualTo("文件大小不能超过 20MB");
        assertThat(r.getData()).isNull();
    }

    @Test
    @DisplayName("bindError：MethodArgumentNotValid/Bind 取首条字段错误的默认文案，code=400")
    void bindErrorReturnsFirstFieldMessage() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "dto");
        binding.addError(new FieldError("dto", "username", "用户名不能为空"));
        BindException ex = new BindException(binding);

        Result r = handler.bindError(ex);

        assertThat(r.getCode()).isEqualTo("400");
        assertThat(r.getMsg()).isEqualTo("用户名不能为空");
    }

    @Test
    @DisplayName("bindError：没有任何字段错误时兜底 msg=请求参数校验失败，code=400")
    void bindErrorWithoutFieldErrorFallsBack() {
        BindException ex = new BindException(new BeanPropertyBindingResult(new Object(), "dto"));

        Result r = handler.bindError(ex);

        assertThat(r.getCode()).isEqualTo("400");
        assertThat(r.getMsg()).isEqualTo("请求参数校验失败");
    }

    @Test
    @DisplayName("constraintError：ConstraintViolationException 取首条 violation 文案，code=400")
    void constraintErrorReturnsFirstViolationMessage() {
        ConstraintViolation<?> violation = mock(ConstraintViolation.class);
        when(violation.getMessage()).thenReturn("页码不能小于1");
        Set<ConstraintViolation<?>> set = new HashSet<>();
        set.add(violation);
        ConstraintViolationException ex = new ConstraintViolationException(set);

        Result r = handler.constraintError(ex);

        assertThat(r.getCode()).isEqualTo("400");
        assertThat(r.getMsg()).isEqualTo("页码不能小于1");
    }

    @Test
    @DisplayName("constraintError：violation 集合为空时兜底 msg=请求参数校验失败，code=400")
    void constraintErrorWithoutViolationFallsBack() {
        Result r = handler.constraintError(new ConstraintViolationException(Set.of()));

        assertThat(r.getCode()).isEqualTo("400");
        assertThat(r.getMsg()).isEqualTo("请求参数校验失败");
    }

    @Test
    @DisplayName("unreadableBody：请求体不是合法 JSON 时返回 400 请求体格式错误")
    void unreadableBodyReturns400() {
        Result r = handler.unreadableBody(new HttpMessageNotReadableException("bad json"));

        assertThat(r.getCode()).isEqualTo("400");
        assertThat(r.getMsg()).isEqualTo("请求体格式错误");
    }

    @Test
    @DisplayName("missingParameter：缺少 @RequestParam 时返回 400 缺少请求参数：<name>")
    void missingParameterReturns400WithName() {
        Result r = handler.missingParameter(new MissingServletRequestParameterException("fid", "Integer"));

        assertThat(r.getCode()).isEqualTo("400");
        assertThat(r.getMsg()).isEqualTo("缺少请求参数：fid");
    }

    @Test
    @DisplayName("typeMismatch：参数类型不匹配时返回 400 请求参数类型错误：<name>")
    void typeMismatchReturns400WithName() {
        Result r = handler.typeMismatch(new MethodArgumentTypeMismatchException("abc", Integer.class, "pageNum", null, null));

        assertThat(r.getCode()).isEqualTo("400");
        assertThat(r.getMsg()).isEqualTo("请求参数类型错误：pageNum");
    }

    @Test
    @DisplayName("missingPart：multipart 缺少文件 part 时返回 400 缺少上传文件")
    void missingPartReturns400() {
        Result r = handler.missingPart(new MissingServletRequestPartException("file"));

        assertThat(r.getCode()).isEqualTo("400");
        assertThat(r.getMsg()).isEqualTo("缺少上传文件");
    }

    @Test
    @DisplayName("uploadTooLarge：超过 multipart 限制时返回 400 文件大小不能超过20MB")
    void uploadTooLargeReturns400() {
        Result r = handler.uploadTooLarge(new MaxUploadSizeExceededException(20L * 1024 * 1024));

        assertThat(r.getCode()).isEqualTo("400");
        assertThat(r.getMsg()).isEqualTo("文件大小不能超过20MB");
    }

    @Test
    @DisplayName("error：非预期异常兜底返回 500 系统异常，不泄露内部异常消息")
    void unexpectedExceptionReturns500WithoutLeakingDetails() {
        Result r = handler.error(request, new IllegalStateException("jdbc:mysql://secret-host/db connection refused"));

        assertThat(r.getCode()).isEqualTo("500");
        assertThat(r.getMsg()).isEqualTo("系统异常");
        assertThat(r.getData()).isNull();
    }
}
