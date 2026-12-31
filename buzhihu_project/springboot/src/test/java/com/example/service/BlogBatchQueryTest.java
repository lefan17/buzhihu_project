package com.example.service;

import com.example.entity.Blog;
import com.example.mapper.BlogMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P2-2 / P2-3 回归测试：
 * - 榜单在 SQL 内排序 + LIMIT，点赞数批量填充；
 * - 推荐候选在 SQL 内按标签粗筛，Java 侧做精确 JSON 标签匹配（拒绝子串伪命中/非法 JSON/自身）。
 */
@ExtendWith(MockitoExtension.class)
class BlogBatchQueryTest {

    @Mock BlogMapper blogMapper;
    @Mock UserService userService;
    @Mock LikesService likesService;
    @Mock CollectService collectService;

    @InjectMocks BlogService blogService;

    private static Blog blog(int id, Integer userId) {
        Blog b = new Blog();
        b.setId(id);
        b.setUserId(userId);
        b.setReadCount(0);
        return b;
    }

    @Test
    @DisplayName("P2-3 selectTop：SQL 排序 + LIMIT 20，点赞数一次 GROUP BY 填充")
    void selectTopUsesSqlLimitAndBatchLikes() {
        Blog b1 = blog(1, null);
        Blog b2 = blog(2, null);
        when(blogMapper.selectTop(20)).thenReturn(new ArrayList<>(List.of(b1, b2)));
        when(likesService.countByFidsAndModule(List.of(1, 2), "博客")).thenReturn(Map.of(1, 7));

        List<Blog> result = blogService.selectTop();

        assertThat(result).extracting(Blog::getId).containsExactly(1, 2);
        assertThat(result.get(0).getLikesCount()).isEqualTo(7);
        assertThat(result.get(1).getLikesCount()).isZero();
        verify(blogMapper, never()).selectAll(any());
        verify(likesService, never()).selectByFidAndModule(anyInt(), any());
    }

    @Test
    @DisplayName("P2-2 selectRecommend：SQL 粗筛候选 + Java 精确标签匹配，拒绝子串/非法JSON/自身，最多 5 条并批量填点赞数")
    void selectRecommendMatchesTagsExactlyAndBatchesLikes() {
        Blog source = blog(10, null);
        source.setTags("[\"Java\",\"Spring\"]");
        when(blogMapper.selectById(10)).thenReturn(source);
        when(likesService.selectByFidAndModule(10, "博客")).thenReturn(1);
        when(collectService.selectByFidAndModule(10, "博客")).thenReturn(2);
        when(likesService.selectUserLikes(10, "博客")).thenReturn(null);
        when(collectService.selectUserCollect(10, "博客")).thenReturn(null);

        Blog match1 = blog(11, 5);
        match1.setTags("[\"Java\",\"C++\"]");
        Blog substringOnly = blog(12, 5);
        substringOnly.setTags("[\"JavaSpring\"]");
        Blog match2 = blog(13, 5);
        match2.setTags("[\"Spring\"]");
        Blog invalidJson = blog(14, 5);
        invalidJson.setTags("not-json");
        Blog self = blog(10, 5);
        self.setTags("[\"Java\"]");
        when(blogMapper.selectRecommend(10, List.of("Java", "Spring")))
                .thenReturn(List.of(match1, substringOnly, match2, invalidJson, self));
        when(likesService.countByFidsAndModule(List.of(11, 13), "博客")).thenReturn(Map.of(11, 4));

        Set<Blog> result = blogService.selectRecommend(10);

        assertThat(result).extracting(Blog::getId).containsExactly(11, 13);
        assertThat(match1.getLikesCount()).isEqualTo(4);
        assertThat(match2.getLikesCount()).isZero();
        verify(blogMapper, never()).selectAll(any());
        verify(likesService, never()).selectByFidAndModule(11, "博客");
    }

    @Test
    @DisplayName("P2-2 selectRecommend：源博客 tags 为非法 JSON → 返回空集合，不查候选、不抛 500")
    void selectRecommendWithBrokenTagsReturnsEmpty() {
        Blog source = blog(10, null);
        source.setTags("[broken");
        when(blogMapper.selectById(10)).thenReturn(source);
        when(likesService.selectByFidAndModule(10, "博客")).thenReturn(0);
        when(collectService.selectByFidAndModule(10, "博客")).thenReturn(0);

        Set<Blog> result = blogService.selectRecommend(10);

        assertThat(result).isEmpty();
        verify(blogMapper, never()).selectRecommend(any(), any());
        verify(blogMapper, never()).selectAll(any());
    }

    @Test
    @DisplayName("P2-2 selectRecommend：源博客无标签 → 返回空集合，不查候选")
    void selectRecommendWithoutTagsReturnsEmpty() {
        Blog source = blog(10, null);
        source.setTags(null);
        when(blogMapper.selectById(10)).thenReturn(source);
        when(likesService.selectByFidAndModule(10, "博客")).thenReturn(0);
        when(collectService.selectByFidAndModule(10, "博客")).thenReturn(0);

        Set<Blog> result = blogService.selectRecommend(10);

        assertThat(result).isEmpty();
        verify(blogMapper, never()).selectRecommend(any(), any());
    }
}
