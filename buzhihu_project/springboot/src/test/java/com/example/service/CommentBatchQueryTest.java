package com.example.service;

import com.example.entity.Comment;
import com.example.mapper.ActivityMapper;
import com.example.mapper.BlogMapper;
import com.example.mapper.CommentMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P2-3 回归测试：selectForUser 的子回复由逐条查询改为一次 IN 查询后按 rootId 分组。
 */
@ExtendWith(MockitoExtension.class)
class CommentBatchQueryTest {

    @Mock CommentMapper commentMapper;
    @Mock NotificationService notificationService;
    @Mock BlogMapper blogMapper;
    @Mock ActivityMapper activityMapper;

    @InjectMocks CommentService commentService;

    private static Comment comment(int id, Integer rootId) {
        Comment c = new Comment();
        c.setId(id);
        c.setRootId(rootId);
        return c;
    }

    @Test
    @DisplayName("P2-3 selectForUser：子回复一条 IN 查询取回后按 rootId 分组，排除根自身，不再逐条查 selectAll")
    void selectForUserLoadsChildrenInOneQuery() {
        Comment r1 = comment(1, 1);
        Comment r2 = comment(2, 2);
        Comment childA = comment(3, 1);
        Comment childB = comment(4, 2);
        Comment rootSelfRow = comment(1, 1);
        Comment childC = comment(5, 1);
        when(commentMapper.selectForUser(any(Comment.class))).thenReturn(new ArrayList<>(List.of(r1, r2)));
        when(commentMapper.selectByRootIds(List.of(1, 2)))
                .thenReturn(List.of(childA, childB, rootSelfRow, childC));

        List<Comment> result = commentService.selectForUser(new Comment());

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getChildren()).extracting(Comment::getId).containsExactly(3, 5);
        assertThat(result.get(1).getChildren()).extracting(Comment::getId).containsExactly(4);
        verify(commentMapper, times(1)).selectByRootIds(List.of(1, 2));
        verify(commentMapper, never()).selectAll(any());
    }

    @Test
    @DisplayName("P2-3 selectForUser：无一级评论 → 返回空列表，不查子回复")
    void selectForUserWithNoRootReturnsEmpty() {
        when(commentMapper.selectForUser(any(Comment.class))).thenReturn(Collections.emptyList());

        List<Comment> result = commentService.selectForUser(new Comment());

        assertThat(result).isEmpty();
        verify(commentMapper, never()).selectByRootIds(any());
    }

    @Test
    @DisplayName("P2-3 selectForUser：一级评论无回复时 children 为空列表（非 null）")
    void selectForUserWithoutChildrenSetsEmptyList() {
        Comment r1 = comment(1, 1);
        when(commentMapper.selectForUser(any(Comment.class))).thenReturn(new ArrayList<>(List.of(r1)));
        when(commentMapper.selectByRootIds(List.of(1))).thenReturn(Collections.emptyList());

        List<Comment> result = commentService.selectForUser(new Comment());

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getChildren()).isNotNull().isEmpty();
    }
}
