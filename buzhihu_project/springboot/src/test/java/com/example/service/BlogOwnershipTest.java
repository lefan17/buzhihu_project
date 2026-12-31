package com.example.service;

import com.example.common.enums.ResultCodeEnum;
import com.example.dto.BlogAddDTO;
import com.example.dto.BlogUpdateDTO;
import com.example.entity.Blog;
import com.example.exception.CustomException;
import com.example.mapper.BlogMapper;
import com.example.mapper.CategoryMapper;
import com.example.mapper.CollectMapper;
import com.example.mapper.CommentMapper;
import com.example.mapper.LikesMapper;
import com.example.mapper.NotificationMapper;
import com.example.mapper.ReportMapper;
import com.example.support.JwtTestSupport;
import com.example.utils.HtmlUtils;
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

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * BlogService 单元测试（Mockito mock Mapper，调用真实 Service 逻辑）。
 * 验证点：博客创建归属（仅 USER 写 userId）、分类存在性、tags JSON 校验、正文 XSS 清洗；
 * 普通用户不能改/删他人博客（403），管理员放行；批量删除先整体校验归属再删除；删除级联清理关联数据。
 */
@ExtendWith(MockitoExtension.class)
class BlogOwnershipTest {

    @Mock
    private BlogMapper blogMapper;
    @Mock
    private CategoryMapper categoryMapper;
    @Mock
    private CommentMapper commentMapper;
    @Mock
    private LikesMapper likesMapper;
    @Mock
    private CollectMapper collectMapper;
    @Mock
    private NotificationMapper notificationMapper;
    @Mock
    private ReportMapper reportMapper;

    @InjectMocks
    private BlogService blogService;

    private static void assertCustomCode(Throwable e, String code, String msgPart) {
        assertThat(e).isInstanceOf(CustomException.class);
        CustomException ce = (CustomException) e;
        assertThat(ce.getCode()).isEqualTo(code);
        assertThat(ce.getMsg()).contains(msgPart);
    }

    private BlogAddDTO addDto(String title, String content, String tags, Integer categoryId) {
        BlogAddDTO dto = new BlogAddDTO();
        dto.setTitle(title);
        dto.setContent(content);
        dto.setTags(tags);
        dto.setCategoryId(categoryId);
        return dto;
    }

    private Blog existing(Integer id, Integer userId) {
        Blog b = new Blog();
        b.setId(id);
        b.setUserId(userId);
        b.setTitle("原标题");
        return b;
    }

    // ---------- 新增 ----------

    @Test
    @DisplayName("add：普通用户发博客写 userId、readCount=0、date 为今天，title trim、content 经 XSS 清洗")
    void addByUserSetsOwnerAndSanitizes() {
        when(categoryMapper.selectById(1)).thenReturn(new com.example.entity.Category());
        doAnswer(inv -> {
            Blog b = inv.getArgument(0);
            b.setId(60);
            return 1;
        }).when(blogMapper).insert(any(Blog.class));
        BlogAddDTO dto = addDto("  我的博客  ", "<p>正文</p><script>alert(1)</script>", "[\"a\",\"b\"]", 1);

        Integer id;
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            id = blogService.add(dto);
        }

        assertThat(id).isEqualTo(60);
        ArgumentCaptor<Blog> captor = ArgumentCaptor.forClass(Blog.class);
        verify(blogMapper).insert(captor.capture());
        Blog saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo(7);
        assertThat(saved.getReadCount()).isZero();
        assertThat(saved.getDate()).isNotBlank();
        assertThat(saved.getTitle()).isEqualTo("我的博客");
        assertThat(saved.getContent()).contains("<p>正文</p>").doesNotContain("<script");
        assertThat(saved.getContent()).isEqualTo(HtmlUtils.sanitize(dto.getContent()));
    }

    @Test
    @DisplayName("add：管理员发博客不写 userId（保持 null），不会把 admin.id 写入 blog.user_id")
    void addByAdminKeepsUserIdNull() {
        when(categoryMapper.selectById(1)).thenReturn(new com.example.entity.Category());
        doAnswer(inv -> {
            Blog b = inv.getArgument(0);
            b.setId(61);
            return 1;
        }).when(blogMapper).insert(any(Blog.class));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            blogService.add(addDto("官方博客", "正文", null, 1));
        }

        ArgumentCaptor<Blog> captor = ArgumentCaptor.forClass(Blog.class);
        verify(blogMapper).insert(captor.capture());
        assertThat(captor.getValue().getUserId()).isNull();
    }

    @Test
    @DisplayName("add：分类不存在抛 400，不执行 insert")
    void addRejectsMissingCategory() {
        when(categoryMapper.selectById(999)).thenReturn(null);

        assertThatThrownBy(() -> blogService.add(addDto("标题", "正文", null, 999)))
                .satisfies(e -> assertCustomCode(e, "400", "博客分类不存在"));
        verify(blogMapper, never()).insert(any(Blog.class));
    }

    @Test
    @DisplayName("add：tags 非合法 JSON 数组时抛 400，不执行 insert")
    void addRejectsInvalidTags() {
        when(categoryMapper.selectById(1)).thenReturn(new com.example.entity.Category());

        assertThatThrownBy(() -> blogService.add(addDto("标题", "正文", "not-json", 1)))
                .satisfies(e -> assertCustomCode(e, "400", "tags 必须是合法 JSON 数组"));
        verify(blogMapper, never()).insert(any(Blog.class));
    }

    @Test
    @DisplayName("add：正文清洗后为空（纯脚本）抛 400，不执行 insert")
    void addRejectsScriptOnlyContent() {
        when(categoryMapper.selectById(1)).thenReturn(new com.example.entity.Category());

        assertThatThrownBy(() -> blogService.add(addDto("标题", "<script>alert(1)</script>", null, 1)))
                .satisfies(e -> assertCustomCode(e, "400", "博客内容消毒后不能为空"));
        verify(blogMapper, never()).insert(any(Blog.class));
    }

    // ---------- 编辑归属 ----------

    private BlogUpdateDTO updateDto(Integer id) {
        BlogUpdateDTO dto = new BlogUpdateDTO();
        dto.setId(id);
        dto.setTitle("  新标题 ");
        dto.setContent("<p>新正文</p><script>evil()</script>");
        dto.setCategoryId(1);
        return dto;
    }

    @Test
    @DisplayName("updateById：普通用户修改自己的博客成功，内容清洗、标题 trim")
    void userUpdatesOwnBlog() {
        when(blogMapper.selectById(10)).thenReturn(existing(10, 7));
        when(categoryMapper.selectById(1)).thenReturn(new com.example.entity.Category());

        Integer id;
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            id = blogService.updateById(updateDto(10));
        }

        assertThat(id).isEqualTo(10);
        ArgumentCaptor<Blog> captor = ArgumentCaptor.forClass(Blog.class);
        verify(blogMapper).updateById(captor.capture());
        assertThat(captor.getValue().getTitle()).isEqualTo("新标题");
        assertThat(captor.getValue().getContent()).doesNotContain("<script");
    }

    @Test
    @DisplayName("updateById：普通用户修改他人博客被拒（403 无权限操作），不执行 update 也不校验分类")
    void userCannotUpdateOthersBlog() {
        when(blogMapper.selectById(10)).thenReturn(existing(10, 8));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> blogService.updateById(updateDto(10)))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verify(blogMapper, never()).updateById(any(Blog.class));
        verifyNoInteractions(categoryMapper);
    }

    @Test
    @DisplayName("updateById：管理员可修改任意用户的博客")
    void adminCanUpdateAnyBlog() {
        when(blogMapper.selectById(10)).thenReturn(existing(10, 8));
        when(categoryMapper.selectById(1)).thenReturn(new com.example.entity.Category());

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            assertThat(blogService.updateById(updateDto(10))).isEqualTo(10);
        }
        verify(blogMapper).updateById(any(Blog.class));
    }

    @Test
    @DisplayName("updateById：博客不存在抛 404 博客不存在，不执行 update")
    void updateMissingBlogThrows404() {
        when(blogMapper.selectById(10)).thenReturn(null);

        assertThatThrownBy(() -> blogService.updateById(updateDto(10)))
                .satisfies(e -> assertCustomCode(e, "404", "博客不存在"));
        verify(blogMapper, never()).updateById(any(Blog.class));
    }

    // ---------- 删除归属与级联 ----------

    @Test
    @DisplayName("deleteById：普通用户删除自己的博客，级联清理评论/点赞/收藏/通知/举报后删主记录")
    void userDeletesOwnBlogCascades() {
        when(blogMapper.selectById(10)).thenReturn(existing(10, 7));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            blogService.deleteById(10);
        }

        verify(commentMapper).deleteByFidAndModule(10, "博客");
        verify(likesMapper).deleteByFidAndModule(10, "博客");
        verify(collectMapper).deleteByFidAndModule(10, "博客");
        verify(notificationMapper).deleteByFidAndModule("博客", 10);
        verify(reportMapper).deleteByFidAndModule("博客", 10);
        verify(blogMapper).deleteById(10);
    }

    @Test
    @DisplayName("deleteById：普通用户删除他人博客被拒（403），不执行任何级联删除")
    void userCannotDeleteOthersBlog() {
        when(blogMapper.selectById(10)).thenReturn(existing(10, 8));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> blogService.deleteById(10))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verify(blogMapper, never()).deleteById(anyInt());
        verifyNoInteractions(commentMapper, likesMapper, collectMapper, notificationMapper, reportMapper);
    }

    @Test
    @DisplayName("deleteById：管理员删除任意用户博客成功，走完整级联")
    void adminDeletesAnyBlogCascades() {
        when(blogMapper.selectById(10)).thenReturn(existing(10, 8));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            blogService.deleteById(10);
        }

        verify(commentMapper).deleteByFidAndModule(10, "博客");
        verify(blogMapper).deleteById(10);
    }

    @Test
    @DisplayName("deleteBatch：普通用户批量删除含他人博客时整批被拒（403），一条都不删")
    void userBatchDeleteWithOthersBlogRejectedAtomically() {
        when(blogMapper.selectById(10)).thenReturn(existing(10, 7)); // 本人
        when(blogMapper.selectById(11)).thenReturn(existing(11, 8)); // 他人

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> blogService.deleteBatch(Arrays.asList(10, 11)))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verify(blogMapper, never()).deleteById(anyInt());
        verifyNoInteractions(commentMapper, likesMapper, collectMapper, notificationMapper, reportMapper);
    }

    @Test
    @DisplayName("deleteBatch：普通用户批量删除全部自己的博客成功，逐个级联清理")
    void userBatchDeleteOwnBlogs() {
        when(blogMapper.selectById(10)).thenReturn(existing(10, 7));
        when(blogMapper.selectById(11)).thenReturn(existing(11, 7));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            blogService.deleteBatch(List.of(10, 11));
        }

        verify(commentMapper).deleteByFidAndModule(10, "博客");
        verify(commentMapper).deleteByFidAndModule(11, "博客");
        verify(blogMapper).deleteById(10);
        verify(blogMapper).deleteById(11);
    }

    @Test
    @DisplayName("deleteBatch：管理员批量删除不查询归属，直接逐个级联删除")
    void adminBatchDeleteAnyBlogs() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            blogService.deleteBatch(List.of(10, 11));
        }

        verify(blogMapper).deleteById(10);
        verify(blogMapper).deleteById(11);
        verify(commentMapper).deleteByFidAndModule(10, "博客");
        verify(commentMapper).deleteByFidAndModule(11, "博客");
    }
}
