package com.example.service;

import com.example.common.enums.ResultCodeEnum;
import com.example.dto.CommentAddDTO;
import com.example.dto.CommentUpdateDTO;
import com.example.entity.Blog;
import com.example.entity.Comment;
import com.example.exception.CustomException;
import com.example.mapper.ActivityMapper;
import com.example.mapper.BlogMapper;
import com.example.mapper.CommentMapper;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * CommentService 单元测试（Mockito mock Mapper，调用真实 Service 逻辑）。
 * 验证点：评论目标存在性校验、父评论归属校验、rootId 继承（二级回复归并到根评论）、
 * XSS 清洗、评论归属权（普通用户不能删他人评论、管理员放行）、批量删除的先校验后删除。
 */
@ExtendWith(MockitoExtension.class)
class CommentServiceTest {

    @Mock
    private CommentMapper commentMapper;
    @Mock
    private NotificationService notificationService;
    @Mock
    private BlogMapper blogMapper;
    @Mock
    private ActivityMapper activityMapper;

    @InjectMocks
    private CommentService commentService;

    private static void assertCustomCode(Throwable e, String code, String msgPart) {
        assertThat(e).isInstanceOf(CustomException.class);
        CustomException ce = (CustomException) e;
        assertThat(ce.getCode()).isEqualTo(code);
        assertThat(ce.getMsg()).contains(msgPart);
    }

    private CommentAddDTO addDto(Integer fid, String module, Integer pid, String content) {
        CommentAddDTO dto = new CommentAddDTO();
        dto.setFid(fid);
        dto.setModule(module);
        dto.setPid(pid);
        dto.setContent(content);
        return dto;
    }

    private Comment existing(Integer id, Integer userId, Integer fid, String module, Integer rootId) {
        Comment c = new Comment();
        c.setId(id);
        c.setUserId(userId);
        c.setFid(fid);
        c.setModule(module);
        c.setRootId(rootId);
        c.setContent("旧内容");
        return c;
    }

    // ---------- 新增评论 ----------

    @Test
    @DisplayName("add 根评论（博客）：写入当前登录用户 id、时间，插入后把 rootId 回填为自己的 id 并更新")
    void addRootBlogCommentSetsRootIdToOwnId() {
        when(blogMapper.selectById(1)).thenReturn(new Blog());
        doAnswer(inv -> {
            Comment c = inv.getArgument(0);
            c.setId(100);
            return 1;
        }).when(commentMapper).insert(any(Comment.class));

        Comment saved;
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            saved = commentService.add(addDto(1, "博客", null, "写得很好"));
        }

        assertThat(saved.getId()).isEqualTo(100);
        assertThat(saved.getRootId()).isEqualTo(100);
        assertThat(saved.getUserId()).isEqualTo(7);
        assertThat(saved.getPid()).isNull();
        assertThat(saved.getContent()).isEqualTo("写得很好");
        assertThat(saved.getTime()).isNotBlank();
        verify(commentMapper).insert(saved);
        verify(commentMapper).updateById(saved);
        verify(notificationService).onComment(saved);
        verifyNoInteractions(activityMapper);
    }

    @Test
    @DisplayName("add 根评论（活动模块）：目标活动存在时插入成功且不查询博客表")
    void addRootActivityComment() {
        when(activityMapper.selectById(3)).thenReturn(new com.example.entity.Activity());
        doAnswer(inv -> {
            Comment c = inv.getArgument(0);
            c.setId(101);
            return 1;
        }).when(commentMapper).insert(any(Comment.class));

        Comment saved;
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            saved = commentService.add(addDto(3, "活动", null, "活动不错"));
        }

        assertThat(saved.getRootId()).isEqualTo(101);
        assertThat(saved.getFid()).isEqualTo(3);
        assertThat(saved.getModule()).isEqualTo("活动");
        verifyNoInteractions(blogMapper);
    }

    @Test
    @DisplayName("add 回复：父评论 rootId 非空（三级回复）时继承父评论的 rootId，不修改 rootId 字段")
    void addReplyInheritsParentRootId() {
        when(blogMapper.selectById(1)).thenReturn(new Blog());
        when(commentMapper.selectById(50)).thenReturn(existing(50, 8, 1, "博客", 40));
        doAnswer(inv -> {
            Comment c = inv.getArgument(0);
            c.setId(102);
            return 1;
        }).when(commentMapper).insert(any(Comment.class));

        Comment saved;
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            saved = commentService.add(addDto(1, "博客", 50, "回复你"));
        }

        assertThat(saved.getPid()).isEqualTo(50);
        assertThat(saved.getRootId()).isEqualTo(40);
        assertThat(saved.getUserId()).isEqualTo(7);
        verify(commentMapper).insert(saved);
        // rootId 已存在，不再回填更新
        verify(commentMapper, never()).updateById(any(Comment.class));
    }

    @Test
    @DisplayName("add 回复：父评论是根评论（rootId 为空）时 rootId 继承为父评论 id")
    void addReplyToRootCommentUsesParentIdAsRoot() {
        when(blogMapper.selectById(1)).thenReturn(new Blog());
        when(commentMapper.selectById(50)).thenReturn(existing(50, 8, 1, "博客", null));
        doAnswer(inv -> {
            Comment c = inv.getArgument(0);
            c.setId(103);
            return 1;
        }).when(commentMapper).insert(any(Comment.class));

        Comment saved;
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            saved = commentService.add(addDto(1, "博客", 50, "回复根评论"));
        }

        assertThat(saved.getRootId()).isEqualTo(50);
        verify(commentMapper, never()).updateById(any(Comment.class));
    }

    @Test
    @DisplayName("add：父评论不存在、属于其他目标或不同模块时被拒（400），不执行 insert")
    void addRejectsInvalidParent() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));

            // 1) 父评论不存在
            when(blogMapper.selectById(1)).thenReturn(new Blog());
            when(commentMapper.selectById(50)).thenReturn(null);
            assertThatThrownBy(() -> commentService.add(addDto(1, "博客", 50, "回复")))
                    .satisfies(e -> assertCustomCode(e, "400", "父评论不存在或与评论对象不匹配"));

            // 2) 父评论属于另一篇博客（fid 不一致）
            when(commentMapper.selectById(51)).thenReturn(existing(51, 8, 2, "博客", null));
            assertThatThrownBy(() -> commentService.add(addDto(1, "博客", 51, "回复")))
                    .satisfies(e -> assertCustomCode(e, "400", "父评论不存在或与评论对象不匹配"));

            // 3) 父评论属于不同模块（活动 vs 博客）
            when(commentMapper.selectById(52)).thenReturn(existing(52, 8, 1, "活动", null));
            assertThatThrownBy(() -> commentService.add(addDto(1, "博客", 52, "回复")))
                    .satisfies(e -> assertCustomCode(e, "400", "父评论不存在或与评论对象不匹配"));
        }
        verify(commentMapper, never()).insert(any(Comment.class));
        verifyNoInteractions(notificationService);
    }

    @Test
    @DisplayName("add：评论的博客不存在时抛 400，不触达评论插入")
    void addRejectsMissingBlogTarget() {
        when(blogMapper.selectById(999)).thenReturn(null);

        assertThatThrownBy(() -> commentService.add(addDto(999, "博客", null, "评论")))
                .satisfies(e -> assertCustomCode(e, "400", "评论的博客不存在"));
        verify(commentMapper, never()).insert(any(Comment.class));
    }

    @Test
    @DisplayName("add：评论的活动不存在时抛 400，不触达评论插入")
    void addRejectsMissingActivityTarget() {
        when(activityMapper.selectById(999)).thenReturn(null);

        assertThatThrownBy(() -> commentService.add(addDto(999, "活动", null, "评论")))
                .satisfies(e -> assertCustomCode(e, "400", "评论的活动不存在"));
        verify(commentMapper, never()).insert(any(Comment.class));
    }

    @Test
    @DisplayName("add：评论内容经 XSS 清洗（去除 script 标签与 onerror 事件属性）后再落库")
    void addSanitizesCommentContent() {
        when(blogMapper.selectById(1)).thenReturn(new Blog());
        String raw = "<p>你好</p><script>alert(1)</script><img src=x onerror=alert(1)>";
        doAnswer(inv -> {
            Comment c = inv.getArgument(0);
            c.setId(110);
            return 1;
        }).when(commentMapper).insert(any(Comment.class));

        Comment saved;
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            saved = commentService.add(addDto(1, "博客", null, raw));
        }

        assertThat(saved.getContent()).isEqualTo(HtmlUtils.sanitize(raw));
        assertThat(saved.getContent()).contains("你好").doesNotContain("<script").doesNotContainIgnoringCase("onerror");
    }

    @Test
    @DisplayName("add：内容全为脚本时清洗后为空被拒（400），不执行 insert")
    void addRejectsScriptOnlyContent() {
        when(blogMapper.selectById(1)).thenReturn(new Blog());
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));

            assertThatThrownBy(() -> commentService.add(addDto(1, "博客", null, "<script>alert(1)</script>")))
                    .satisfies(e -> assertCustomCode(e, "400", "评论内容消毒后不能为空"));
        }
        verify(commentMapper, never()).insert(any(Comment.class));
    }

    @Test
    @DisplayName("add：评论内容超过 1000 字符被拒（400），不执行 insert")
    void addRejectsOverlongContent() {
        when(blogMapper.selectById(1)).thenReturn(new Blog());
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));

            assertThatThrownBy(() -> commentService.add(addDto(1, "博客", null, "a".repeat(1001))))
                    .satisfies(e -> assertCustomCode(e, "400", "评论内容不能超过1000个字符"));
        }
        verify(commentMapper, never()).insert(any(Comment.class));
    }

    @Test
    @DisplayName("add：通知服务异常不影响评论落库（异常被吞掉，评论正常返回）")
    void addNotificationFailureIsSwallowed() {
        when(blogMapper.selectById(1)).thenReturn(new Blog());
        doAnswer(inv -> {
            Comment c = inv.getArgument(0);
            c.setId(111);
            return 1;
        }).when(commentMapper).insert(any(Comment.class));
        doThrow(new RuntimeException("notify down")).when(notificationService).onComment(any(Comment.class));

        Comment saved;
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            saved = commentService.add(addDto(1, "博客", null, "正常评论"));
        }

        assertThat(saved.getId()).isEqualTo(111);
        verify(commentMapper).insert(saved);
        verify(notificationService).onComment(saved);
    }

    // ---------- 删除评论：归属权与级联 ----------

    @Test
    @DisplayName("deleteById：普通用户删除自己的根评论，按 rootId 级联删除整串回复")
    void userDeletesOwnRootCommentCascades() {
        when(commentMapper.selectById(10)).thenReturn(existing(10, 7, 1, "博客", 10));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            commentService.deleteById(10);
        }

        verify(commentMapper).deleteByRootId(10);
        verify(commentMapper, never()).deleteById(anyInt());
    }

    @Test
    @DisplayName("deleteById：普通用户删除自己的回复评论（rootId 指向他人根评论），只删单条不级联")
    void userDeletesOwnReplyOnlyDeletesSingle() {
        when(commentMapper.selectById(11)).thenReturn(existing(11, 7, 1, "博客", 10));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            commentService.deleteById(11);
        }

        verify(commentMapper).deleteById(11);
        verify(commentMapper, never()).deleteByRootId(anyInt());
    }

    @Test
    @DisplayName("deleteById：普通用户删除他人评论被拒（403 无权限操作），不发生任何删除")
    void userCannotDeleteOthersComment() {
        when(commentMapper.selectById(10)).thenReturn(existing(10, 8, 1, "博客", 10));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> commentService.deleteById(10))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verify(commentMapper, never()).deleteByRootId(anyInt());
        verify(commentMapper, never()).deleteById(anyInt());
    }

    @Test
    @DisplayName("deleteById：管理员可删除他人根评论并级联回复")
    void adminCanDeleteAnyComment() {
        when(commentMapper.selectById(10)).thenReturn(existing(10, 8, 1, "博客", 10));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            commentService.deleteById(10);
        }

        verify(commentMapper).deleteByRootId(10);
    }

    @Test
    @DisplayName("deleteById：评论不存在时直接返回，不执行删除也不查当前用户")
    void deleteMissingCommentIsNoOp() {
        when(commentMapper.selectById(404)).thenReturn(null);

        commentService.deleteById(404);

        verify(commentMapper, never()).deleteById(anyInt());
        verify(commentMapper, never()).deleteByRootId(anyInt());
    }

    @Test
    @DisplayName("deleteBatch：普通用户批量删除含他人评论时整批被拒（403），一条都不删")
    void batchDeleteChecksAllOwnershipBeforeAnyDelete() {
        when(commentMapper.selectById(10)).thenReturn(existing(10, 7, 1, "博客", 10)); // 本人根评论
        when(commentMapper.selectById(11)).thenReturn(existing(11, 8, 1, "博客", 11)); // 他人评论

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> commentService.deleteBatch(Arrays.asList(10, 11)))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verify(commentMapper, never()).deleteByRootId(anyInt());
        verify(commentMapper, never()).deleteById(anyInt());
    }

    @Test
    @DisplayName("deleteBatch：普通用户批量删除全部自己的评论成功，根评论级联、回复单删")
    void userBatchDeleteOwnComments() {
        when(commentMapper.selectById(10)).thenReturn(existing(10, 7, 1, "博客", 10));
        when(commentMapper.selectById(11)).thenReturn(existing(11, 7, 1, "博客", 10));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            commentService.deleteBatch(Arrays.asList(10, 11));
        }

        verify(commentMapper).deleteByRootId(10);
        verify(commentMapper).deleteById(11);
    }

    @Test
    @DisplayName("deleteBatch：管理员批量删除可直接删除任意用户评论")
    void adminBatchDeleteAnyComments() {
        when(commentMapper.selectById(10)).thenReturn(existing(10, 8, 1, "博客", 10));
        when(commentMapper.selectById(11)).thenReturn(existing(11, 9, 1, "博客", 10));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            commentService.deleteBatch(Arrays.asList(10, 11));
        }

        verify(commentMapper).deleteByRootId(10);
        verify(commentMapper).deleteById(11);
    }

    // ---------- 修改评论 ----------

    @Test
    @DisplayName("updateById：评论内容经 XSS 清洗后再更新，保留白名单标签")
    void updateSanitizesContent() {
        String raw = "<b>加粗</b><script>steal()</script>";
        CommentUpdateDTO dto = new CommentUpdateDTO();
        dto.setId(10);
        dto.setContent(raw);

        commentService.updateById(dto);

        ArgumentCaptor<Comment> captor = ArgumentCaptor.forClass(Comment.class);
        verify(commentMapper).updateById(captor.capture());
        Comment updated = captor.getValue();
        assertThat(updated.getId()).isEqualTo(10);
        assertThat(updated.getContent()).contains("<b>加粗</b>").doesNotContain("<script").doesNotContain("steal()");
        assertThat(updated.getContent()).isEqualTo(HtmlUtils.sanitize(raw));
    }
}
