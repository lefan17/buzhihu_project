package com.example.service;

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
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P1-4 回归测试：活动“结束日期”当天仍视为未结束、可报名；次日起才结束。
 */
@ExtendWith(MockitoExtension.class)
class ActivityDateBoundaryTest {

    @Mock ActivityMapper activityMapper;
    @Mock ActivitySignMapper activitySignMapper;
    @Mock ActivitySignService activitySignService;
    @Mock LikesService likesService;
    @Mock CollectService collectService;
    @Mock NotificationService notificationService;

    @InjectMocks ActivityService activityService;
    @InjectMocks ActivitySignService signService;

    private static Activity activity(String end) {
        Activity a = new Activity();
        a.setId(1);
        a.setEnd(end);
        a.setReadCount(0);
        return a;
    }

    private static ActivitySign signOf(int activityId) {
        ActivitySign s = new ActivitySign();
        s.setActivityId(activityId);
        return s;
    }

    @Test
    @DisplayName("setAct：结束日期为今天 → isEnd=false；为昨天 → isEnd=true")
    void endDateTodayIsNotEnded() {
        when(activityMapper.selectById(1)).thenReturn(activity(LocalDate.now().toString()));
        when(activityMapper.selectById(2)).thenReturn(activity(LocalDate.now().minusDays(1).toString()));
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.anonymous());

            Activity today = activityService.selectById(1);
            assertThat(today.getIsEnd()).isFalse();

            Activity yesterday = activityService.selectById(2);
            assertThat(yesterday.getIsEnd()).isTrue();
        }
    }

    @Test
    @DisplayName("报名：结束日期为今天（23:59 前仍算进行中）可以报名并写入")
    void signAllowedOnEndDate() {
        when(activityMapper.selectById(1)).thenReturn(activity(LocalDate.now().toString()));
        when(activitySignMapper.selectByActivityIdAndUserId(1, 7)).thenReturn(null);
        when(activityMapper.incrementSignCount(1)).thenReturn(1);
        ActivitySign sign = signOf(1);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            signService.add(sign);
        }

        verify(activitySignMapper).insert(sign);
        assertThat(sign.getUserId()).isEqualTo(7);
    }

    @Test
    @DisplayName("报名：结束日期为昨天 → 5009 活动已结束，不占用名额、不写库")
    void signRejectedAfterEndDate() {
        when(activityMapper.selectById(1)).thenReturn(activity(LocalDate.now().minusDays(1).toString()));
        ActivitySign sign = signOf(1);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> signService.add(sign))
                    .isInstanceOf(CustomException.class)
                    .satisfies(e -> assertThat(((CustomException) e).getCode()).isEqualTo("5009"));
        }

        verify(activityMapper, never()).incrementSignCount(anyInt());
        verify(activitySignMapper, never()).insert(any());
    }
}
