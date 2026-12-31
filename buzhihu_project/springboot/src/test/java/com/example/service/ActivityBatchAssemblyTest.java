package com.example.service;

import com.example.entity.Activity;
import com.example.exception.CustomException;
import com.example.mapper.ActivityMapper;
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
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P2-1 / P2-3 回归测试：活动状态与计数批量装配（替代逐行 6 查询的 N+1）、
 * selectTop 补齐状态字段、selectById 不存在返回 404。
 */
@ExtendWith(MockitoExtension.class)
class ActivityBatchAssemblyTest {

    @Mock ActivityMapper activityMapper;
    @Mock ActivitySignService activitySignService;
    @Mock LikesService likesService;
    @Mock CollectService collectService;

    @InjectMocks ActivityService activityService;

    private static Activity activity(int id, String end) {
        Activity a = new Activity();
        a.setId(id);
        a.setEnd(end);
        a.setReadCount(0);
        return a;
    }

    @Test
    @DisplayName("P2-3 selectTop：报名/点赞/收藏分别用 1 条 GROUP BY + 1 条 IN 批量装配，不再逐行查询")
    void selectTopAssemblesStatusInBatch() {
        Activity a1 = activity(1, LocalDate.now().toString());
        Activity a2 = activity(2, LocalDate.now().minusDays(1).toString());
        when(activityMapper.selectTop(2)).thenReturn(List.of(a1, a2));
        when(activitySignService.countByActivityIds(List.of(1, 2))).thenReturn(Map.of(1, 5));
        when(likesService.countByFidsAndModule(List.of(1, 2), "活动")).thenReturn(Map.of(2, 10));
        when(collectService.countByFidsAndModule(List.of(1, 2), "活动")).thenReturn(Map.of(1, 3, 2, 4));
        when(activitySignService.selectSignedActivityIds(7, List.of(1, 2))).thenReturn(Set.of(1));
        when(likesService.selectFidsByUserAndModule(7, "活动", List.of(1, 2))).thenReturn(Set.of(2));
        when(collectService.selectFidsByUserAndModule(7, "活动", List.of(1, 2))).thenReturn(Set.of(2));

        List<Activity> result;
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            result = activityService.selectTop();
        }

        assertThat(result).hasSize(2);
        assertThat(a1.getIsEnd()).isFalse();
        assertThat(a2.getIsEnd()).isTrue();
        assertThat(a1.getSignCount()).isEqualTo(5);
        assertThat(a2.getSignCount()).isZero();
        assertThat(a1.getLikesCount()).isZero();
        assertThat(a2.getLikesCount()).isEqualTo(10);
        assertThat(a1.getCollectCount()).isEqualTo(3);
        assertThat(a2.getCollectCount()).isEqualTo(4);
        assertThat(a1.getIsSign()).isTrue();
        assertThat(a2.getIsSign()).isFalse();
        assertThat(a1.getIsLike()).isFalse();
        assertThat(a2.getIsLike()).isTrue();
        assertThat(a1.getIsCollect()).isFalse();
        assertThat(a2.getIsCollect()).isTrue();

        verify(activityMapper).selectTop(2);
        verify(activityMapper, never()).selectAll(any());
        verify(activitySignService, never()).selectByActivityIdAndUserId(anyInt(), anyInt());
        verify(activitySignService, never()).countByActivityId(anyInt());
        verify(likesService, never()).selectByFidAndModule(anyInt(), any());
        verify(likesService, never()).selectUserLikes(anyInt(), any());
        verify(collectService, never()).selectByFidAndModule(anyInt(), any());
        verify(collectService, never()).selectUserCollect(anyInt(), any());
    }

    @Test
    @DisplayName("P2-1 selectById：活动不存在返回 404（与博客详情一致，不再 200 + data=null）")
    void selectByIdMissingReturnsNotFound() {
        when(activityMapper.selectById(999)).thenReturn(null);

        assertThatThrownBy(() -> activityService.selectById(999))
                .isInstanceOf(CustomException.class)
                .satisfies(e -> {
                    CustomException ce = (CustomException) e;
                    assertThat(ce.getCode()).isEqualTo("404");
                    assertThat(ce.getMsg()).contains("活动不存在");
                });
    }

    @Test
    @DisplayName("P2-3 selectTop：匿名用户不查询用户态（报名/点赞/收藏），仍填充计数与 isEnd")
    void anonymousSelectTopSkipsUserStateQueries() {
        Activity a1 = activity(1, LocalDate.now().toString());
        when(activityMapper.selectTop(2)).thenReturn(List.of(a1));
        when(activitySignService.countByActivityIds(List.of(1))).thenReturn(Map.of(1, 2));
        when(likesService.countByFidsAndModule(List.of(1), "活动")).thenReturn(Map.of(1, 6));
        when(collectService.countByFidsAndModule(List.of(1), "活动")).thenReturn(Map.of());

        List<Activity> result;
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.anonymous());
            result = activityService.selectTop();
        }

        assertThat(result).hasSize(1);
        Activity a = result.get(0);
        assertThat(a.getSignCount()).isEqualTo(2);
        assertThat(a.getLikesCount()).isEqualTo(6);
        assertThat(a.getCollectCount()).isZero();
        assertThat(a.getIsSign()).isFalse();
        assertThat(a.getIsLike()).isFalse();
        assertThat(a.getIsCollect()).isFalse();

        verify(activitySignService, never()).selectSignedActivityIds(any(), any());
        verify(likesService, never()).selectFidsByUserAndModule(any(), any(), any());
        verify(collectService, never()).selectFidsByUserAndModule(any(), any(), any());
    }
}
