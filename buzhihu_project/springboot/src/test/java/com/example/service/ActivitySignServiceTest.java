package com.example.service;

import com.example.common.enums.ResultCodeEnum;
import com.example.entity.Activity;
import com.example.entity.ActivitySign;
import com.example.exception.CustomException;
import com.example.mapper.ActivityMapper;
import com.example.mapper.ActivitySignMapper;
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
import org.springframework.dao.DuplicateKeyException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * ActivitySignService 单元测试（Mockito mock Mapper，调用真实 Service 逻辑）。
 * 验证点：报名需登录、活动存在、活动未结束（按 end 日期）、未重复报名、名额未满（原子 incrementSignCount 返回 0 即拒）；
 * userId 强制取当前登录用户；并发唯一键冲突转业务错误；通知失败不影响报名；
 * 取消报名/管理员删除报名时仅在实际删除行数 > 0 时回补名额。
 */
@ExtendWith(MockitoExtension.class)
class ActivitySignServiceTest {

    @Mock
    private ActivitySignMapper activitySignMapper;
    @Mock
    private ActivityMapper activityMapper;
    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private ActivitySignService activitySignService;

    private static void assertCustomCode(Throwable e, String code, String msgPart) {
        assertThat(e).isInstanceOf(CustomException.class);
        CustomException ce = (CustomException) e;
        assertThat(ce.getCode()).isEqualTo(code);
        assertThat(ce.getMsg()).contains(msgPart);
    }

    private Activity activity(Integer id, String end) {
        Activity a = new Activity();
        a.setId(id);
        a.setEnd(end);
        return a;
    }

    private ActivitySign sign(Integer activityId, Integer userId) {
        ActivitySign s = new ActivitySign();
        s.setActivityId(activityId);
        s.setUserId(userId);
        return s;
    }

    // ---------- 报名 ----------

    @Test
    @DisplayName("add：报名成功——userId 以登录 token 为准（覆盖请求体），名额 -1 原子占用，写时间、落库、发通知")
    void addSuccess() {
        when(activityMapper.selectById(1)).thenReturn(activity(1, "2099-12-31"));
        when(activitySignMapper.selectByActivityIdAndUserId(1, 7)).thenReturn(null);
        when(activityMapper.incrementSignCount(1)).thenReturn(1);
        ActivitySign input = sign(1, 999); // 伪造的他人 userId

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            activitySignService.add(input);
        }

        assertThat(input.getUserId()).isEqualTo(7);
        assertThat(input.getTime()).isNotBlank();
        verify(activityMapper).incrementSignCount(1);
        verify(activitySignMapper).insert(input);
        verify(notificationService).onSign(input);
    }

    @Test
    @DisplayName("add：未登录（当前用户为空账号）抛 5002 USER_NOT_LOGIN，不触达 Mapper")
    void addRejectsNotLoggedIn() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.anonymous());
            assertThatThrownBy(() -> activitySignService.add(sign(1, 7)))
                    .satisfies(e -> assertCustomCode(e, "5002", "用户未登录"));
        }
        verifyNoInteractions(activityMapper, activitySignMapper, notificationService);
    }

    @Test
    @DisplayName("add：活动不存在抛 5010 ACTIVITY_NOT_EXIST，不占名额")
    void addRejectsMissingActivity() {
        when(activityMapper.selectById(404)).thenReturn(null);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> activitySignService.add(sign(404, 7)))
                    .satisfies(e -> assertCustomCode(e, "5010", "活动"));
        }
        verify(activityMapper, never()).incrementSignCount(anyInt());
        verify(activitySignMapper, never()).insert(any(ActivitySign.class));
    }

    @Test
    @DisplayName("add：活动已过期（end=2020-01-01）抛 5009 ACTIVITY_ENDED，不占名额")
    void addRejectsEndedActivity() {
        when(activityMapper.selectById(1)).thenReturn(activity(1, "2020-01-01"));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> activitySignService.add(sign(1, 7)))
                    .satisfies(e -> assertCustomCode(e, "5009", "已结束"));
        }
        verify(activityMapper, never()).incrementSignCount(anyInt());
        verify(activitySignMapper, never()).insert(any(ActivitySign.class));
    }

    @Test
    @DisplayName("add：已报名过（存在 activity_id+user_id 记录）抛 5006 ACTIVITY_SIGN_ERROR，不占名额")
    void addRejectsDuplicateSign() {
        when(activityMapper.selectById(1)).thenReturn(activity(1, "2099-12-31"));
        when(activitySignMapper.selectByActivityIdAndUserId(1, 7)).thenReturn(sign(1, 7));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> activitySignService.add(sign(1, 7)))
                    .satisfies(e -> assertCustomCode(e, "5006", "报名"));
        }
        verify(activityMapper, never()).incrementSignCount(anyInt());
        verify(activitySignMapper, never()).insert(any(ActivitySign.class));
    }

    @Test
    @DisplayName("add：名额已满（原子 incrementSignCount 返回 0）抛 5008 ACTIVITY_FULL，不落库、不发通知")
    void addRejectsWhenFull() {
        when(activityMapper.selectById(1)).thenReturn(activity(1, "2099-12-31"));
        when(activitySignMapper.selectByActivityIdAndUserId(1, 7)).thenReturn(null);
        when(activityMapper.incrementSignCount(1)).thenReturn(0);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> activitySignService.add(sign(1, 7)))
                    .satisfies(e -> assertCustomCode(e, "5008", "已满"));
        }
        verify(activityMapper).incrementSignCount(1);
        verify(activitySignMapper, never()).insert(any(ActivitySign.class));
        verifyNoInteractions(notificationService);
    }

    @Test
    @DisplayName("add：并发下唯一键冲突（DuplicateKeyException）转为 5006 业务错误（事务回滚已占名额）")
    void addMapsDuplicateKeyRace() {
        when(activityMapper.selectById(1)).thenReturn(activity(1, "2099-12-31"));
        when(activitySignMapper.selectByActivityIdAndUserId(1, 7)).thenReturn(null);
        when(activityMapper.incrementSignCount(1)).thenReturn(1);
        doThrow(new DuplicateKeyException("uk_activity_user")).when(activitySignMapper).insert(any(ActivitySign.class));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> activitySignService.add(sign(1, 7)))
                    .satisfies(e -> assertCustomCode(e, "5006", "报名"));
        }
        verify(notificationService, never()).onSign(any(ActivitySign.class));
    }

    @Test
    @DisplayName("add：通知服务异常被吞掉，报名仍成功落库")
    void addNotificationFailureSwallowed() {
        when(activityMapper.selectById(1)).thenReturn(activity(1, "2099-12-31"));
        when(activitySignMapper.selectByActivityIdAndUserId(1, 7)).thenReturn(null);
        when(activityMapper.incrementSignCount(1)).thenReturn(1);
        doThrow(new RuntimeException("notify down")).when(notificationService).onSign(any(ActivitySign.class));
        ActivitySign input = sign(1, 7);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            activitySignService.add(input);
        }

        verify(activitySignMapper).insert(input);
        verify(notificationService).onSign(input);
    }

    // ---------- 取消报名 / 管理员删除 ----------

    @Test
    @DisplayName("deleteById：非管理员抛 403 无权限操作，不触达 Mapper")
    void deleteByIdRejectsNonAdmin() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> activitySignService.deleteById(3))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verifyNoInteractions(activitySignMapper, activityMapper);
    }

    @Test
    @DisplayName("deleteById：管理员删除成功（rows=1）时回补名额 decrementSignCount")
    void adminDeleteDecrementsSignCount() {
        ActivitySign existing = sign(1, 7);
        existing.setId(3);
        when(activitySignMapper.selectById(3)).thenReturn(existing);
        when(activitySignMapper.deleteById(3)).thenReturn(1);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            activitySignService.deleteById(3);
        }

        verify(activitySignMapper).deleteById(3);
        verify(activityMapper).decrementSignCount(1);
    }

    @Test
    @DisplayName("deleteById：管理员删除时 rows=0（并发已删/空删）不回补名额，避免 sign_count 漂移")
    void adminDeleteWithZeroRowsDoesNotDecrement() {
        ActivitySign existing = sign(1, 7);
        existing.setId(3);
        when(activitySignMapper.selectById(3)).thenReturn(existing);
        when(activitySignMapper.deleteById(3)).thenReturn(0);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            activitySignService.deleteById(3);
        }

        verify(activityMapper, never()).decrementSignCount(anyInt());
    }

    @Test
    @DisplayName("deleteById：报名记录不存在时直接返回，不执行删除也不回补名额")
    void adminDeleteMissingSignIsNoOp() {
        when(activitySignMapper.selectById(3)).thenReturn(null);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            activitySignService.deleteById(3);
        }

        verify(activitySignMapper, never()).deleteById(anyInt());
        verify(activityMapper, never()).decrementSignCount(anyInt());
    }

    @Test
    @DisplayName("deleteByActivityId：当前用户取消报名——按 当前用户id 查自己的报名并删除，成功删除后回补名额")
    void cancelOwnSignDecrements() {
        ActivitySign own = sign(1, 7);
        own.setId(3);
        when(activitySignMapper.selectByActivityIdAndUserId(1, 7)).thenReturn(own);
        when(activitySignMapper.deleteById(3)).thenReturn(1);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            activitySignService.deleteByActivityId(1);
        }

        verify(activitySignMapper).selectByActivityIdAndUserId(1, 7);
        verify(activitySignMapper).deleteById(3);
        verify(activityMapper).decrementSignCount(1);
    }

    @Test
    @DisplayName("deleteByActivityId：未报名该活动时不做任何删除与名额回补")
    void cancelNotFoundSignIsNoOp() {
        when(activitySignMapper.selectByActivityIdAndUserId(1, 7)).thenReturn(null);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            activitySignService.deleteByActivityId(1);
        }

        verify(activitySignMapper, never()).deleteById(anyInt());
        verify(activityMapper, never()).decrementSignCount(anyInt());
    }

    @Test
    @DisplayName("deleteByActivityId：删除行数 rows=0 时不回补名额")
    void cancelWithZeroRowsDoesNotDecrement() {
        ActivitySign own = sign(1, 7);
        own.setId(3);
        when(activitySignMapper.selectByActivityIdAndUserId(1, 7)).thenReturn(own);
        when(activitySignMapper.deleteById(3)).thenReturn(0);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            activitySignService.deleteByActivityId(1);
        }

        verify(activityMapper, never()).decrementSignCount(anyInt());
    }
}
