package com.example.service;

import com.example.entity.Blog;
import com.example.entity.User;
import com.example.mapper.BlogMapper;
import com.example.support.JwtTestSupport;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * P1-1 回归测试：公开博客详情不泄露作者手机/邮箱/密码/状态等私有字段。
 */
@ExtendWith(MockitoExtension.class)
class BlogAuthorPrivacyTest {

    @Mock BlogMapper blogMapper;
    @Mock UserService userService;
    @Mock LikesService likesService;
    @Mock CollectService collectService;

    @InjectMocks
    BlogService blogService;

    @Test
    @DisplayName("selectById：blog.user 仅含公开字段，序列化结果不含作者手机/邮箱/密码")
    void publicBlogDetailDoesNotLeakAuthorPrivateFields() throws Exception {
        Blog blog = new Blog();
        blog.setId(10);
        blog.setUserId(2);
        blog.setTitle("标题");
        blog.setContent("<p>正文</p>");
        blog.setReadCount(0);
        when(blogMapper.selectById(10)).thenReturn(blog);

        User author = JwtTestSupport.user(2, 3);
        author.setName("李四");
        author.setAvatar("/files/a.png");
        author.setPhone("13800000002");
        author.setEmail("lisi@xm.com");
        author.setPassword("$2a$10$secret");
        author.setStatus("0");
        author.setCreateTime("2023-01-01");
        author.setBirth("2000-01-15");
        when(userService.selectById(2)).thenReturn(author);
        when(blogMapper.selectUserBlog(2)).thenReturn(List.of(blog));
        // P2-3：作者博客的点赞/收藏总数改为一次 GROUP BY 批量统计
        when(likesService.countByFidsAndModule(List.of(10), "博客")).thenReturn(Map.of(10, 3));
        when(collectService.countByFidsAndModule(List.of(10), "博客")).thenReturn(Map.of(10, 2));
        when(likesService.selectUserLikes(10, "博客")).thenReturn(null);
        when(collectService.selectUserCollect(10, "博客")).thenReturn(null);

        Blog result = blogService.selectById(10);

        assertThat(result.getUser()).isNotNull();
        assertThat(result.getUser().getId()).isEqualTo(2);
        assertThat(result.getUser().getName()).isEqualTo("李四");
        assertThat(result.getUser().getAvatar()).isEqualTo("/files/a.png");
        assertThat(result.getUser().getPhone()).isNull();
        assertThat(result.getUser().getEmail()).isNull();
        assertThat(result.getUser().getPassword()).isNull();
        assertThat(result.getUser().getStatus()).isNull();
        // P2-3：复用批量统计结果，当前博客计数正确
        assertThat(result.getLikesCount()).isEqualTo(3);
        assertThat(result.getCollectCount()).isEqualTo(2);

        String json = new ObjectMapper().writeValueAsString(result);
        assertThat(json).doesNotContain("13800000002").doesNotContain("lisi@xm.com")
                .doesNotContain("$2a$10$secret");
    }
}
