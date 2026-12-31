package com.example.service;

import com.example.entity.Activity;
import com.example.entity.Blog;
import com.example.entity.Comment;
import com.example.entity.Report;
import com.example.exception.CustomException;
import com.example.mapper.ActivityMapper;
import com.example.mapper.BlogMapper;
import com.example.mapper.CommentMapper;
import com.example.mapper.ReportMapper;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * ReportService 单元测试（Mockito mock Mapper/Service，调用真实 Service 逻辑）。
 * 验证点：举报模块白名单、被举报内容存在性、同一用户对同一目标待处理举报去重、userId 取当前登录用户；
 * 处理举报：动作白名单、防重复处理、DELETE 删除内容并回执作者+举报人、IGNORE 只回执举报人、
 * BAN 封禁归属作者并回执、无 USER 作者的内容拒绝 BAN（防错封同号用户）、通知异常不影响主流程。
 */
@ExtendWith(MockitoExtension.class)
class ReportServiceTest {

    @Mock
    private ReportMapper reportMapper;
    @Mock
    private BlogMapper blogMapper;
    @Mock
    private ActivityMapper activityMapper;
    @Mock
    private CommentMapper commentMapper;
    @Mock
    private BlogService blogService;
    @Mock
    private ActivityService activityService;
    @Mock
    private CommentService commentService;
    @Mock
    private UserService userService;
    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private ReportService reportService;

    private static void assertCustomCode(Throwable e, String code, String msgPart) {
        assertThat(e).isInstanceOf(CustomException.class);
        CustomException ce = (CustomException) e;
        assertThat(ce.getCode()).isEqualTo(code);
        assertThat(ce.getMsg()).contains(msgPart);
    }

    private Report report(Integer fid, String module, String reason) {
        Report r = new Report();
        r.setFid(fid);
        r.setModule(module);
        r.setReason(reason);
        return r;
    }

    private Blog blog(Integer id, Integer userId) {
        Blog b = new Blog();
        b.setId(id);
        b.setUserId(userId);
        return b;
    }

    private Activity activity(Integer id, Integer userId) {
        Activity a = new Activity();
        a.setId(id);
        a.setUserId(userId);
        return a;
    }

    private Comment comment(Integer id, Integer userId) {
        Comment c = new Comment();
        c.setId(id);
        c.setUserId(userId);
        return c;
    }

    // ---------- 新增举报：参数校验与去重 ----------

    @Test
    @DisplayName("add：合法博客举报——写入当前用户 id、时间、status=0 后落库")
    void addValidBlogReport() {
        when(blogMapper.selectById(1)).thenReturn(blog(1, 8));
        when(reportMapper.countPendingByUserAndTarget(7, "博客", 1)).thenReturn(0);
        Report input = report(1, "博客", "内容违规");

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            reportService.add(input);
        }

        assertThat(input.getUserId()).isEqualTo(7);
        assertThat(input.getStatus()).isZero();
        assertThat(input.getTime()).isNotBlank();
        assertThat(input.getReason()).isEqualTo("内容违规");
        verify(reportMapper).insert(input);
    }

    @Test
    @DisplayName("add：非法举报模块（非 博客/活动/评论）被拒（400），不触达 Mapper")
    void addRejectsInvalidModule() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> reportService.add(report(1, "用户", "x")))
                    .satisfies(e -> assertCustomCode(e, "400", "举报对象类型不合法"));
        }
        verifyNoInteractions(reportMapper, blogMapper, activityMapper, commentMapper);
    }

    @Test
    @DisplayName("add：被举报内容不存在或 fid 为空时被拒（400 举报的内容不存在），不执行 insert")
    void addRejectsMissingTargetOrNullFid() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));

            // 博客不存在
            when(blogMapper.selectById(1)).thenReturn(null);
            assertThatThrownBy(() -> reportService.add(report(1, "博客", "x")))
                    .satisfies(e -> assertCustomCode(e, "400", "举报的内容不存在"));
            // 活动不存在
            when(activityMapper.selectById(2)).thenReturn(null);
            assertThatThrownBy(() -> reportService.add(report(2, "活动", "x")))
                    .satisfies(e -> assertCustomCode(e, "400", "举报的内容不存在"));
            // 评论不存在
            when(commentMapper.selectById(3)).thenReturn(null);
            assertThatThrownBy(() -> reportService.add(report(3, "评论", "x")))
                    .satisfies(e -> assertCustomCode(e, "400", "举报的内容不存在"));
            // fid 为空
            assertThatThrownBy(() -> reportService.add(report(null, "博客", "x")))
                    .satisfies(e -> assertCustomCode(e, "400", "举报的内容不存在"));
        }
        verify(reportMapper, never()).insert(any(Report.class));
    }

    @Test
    @DisplayName("add：同一用户对同一目标已有待处理举报时被拒（400 你已举报该内容，请勿重复举报）")
    void addRejectsDuplicatePendingReport() {
        when(blogMapper.selectById(1)).thenReturn(blog(1, 8));
        when(reportMapper.countPendingByUserAndTarget(7, "博客", 1)).thenReturn(1);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> reportService.add(report(1, "博客", "重复举报")))
                    .satisfies(e -> assertCustomCode(e, "400", "你已举报该内容，请勿重复举报"));
        }
        verify(reportMapper, never()).insert(any(Report.class));
    }

    @Test
    @DisplayName("add：未登录（当前用户为空账号）抛 5002 用户未登录，不触达 Mapper")
    void addRejectsNotLoggedIn() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.anonymous());
            assertThatThrownBy(() -> reportService.add(report(1, "博客", "x")))
                    .satisfies(e -> assertCustomCode(e, "5002", "用户未登录"));
        }
        verifyNoInteractions(reportMapper, blogMapper, activityMapper, commentMapper);
    }

    // ---------- 处理举报 ----------

    private Report pending(Integer id, Integer fid, String module, Integer reporterId) {
        Report r = new Report();
        r.setId(id);
        r.setFid(fid);
        r.setModule(module);
        r.setUserId(reporterId);
        r.setStatus(0);
        return r;
    }

    @Test
    @DisplayName("handle：非法动作（非 IGNORE/DELETE/BAN）被拒（400），不查询举报记录")
    void handleRejectsInvalidAction() {
        assertThatThrownBy(() -> reportService.handle(5, "DROP"))
                .satisfies(e -> assertCustomCode(e, "400", "处理动作不合法"));
        verifyNoInteractions(reportMapper, blogMapper, activityMapper, commentMapper);
    }

    @Test
    @DisplayName("handle：举报记录不存在被拒（400 举报记录不存在）")
    void handleRejectsMissingReport() {
        when(reportMapper.selectById(5)).thenReturn(null);

        assertThatThrownBy(() -> reportService.handle(5, "DELETE"))
                .satisfies(e -> assertCustomCode(e, "400", "举报记录不存在"));
        verify(reportMapper, never()).updateById(any(Report.class));
    }

    @Test
    @DisplayName("handle：已处理（status=1）的举报不可重复处理（400），不发生任何删除/封禁")
    void handleRejectsAlreadyHandled() {
        Report handled = pending(5, 1, "博客", 7);
        handled.setStatus(1);
        when(reportMapper.selectById(5)).thenReturn(handled);

        assertThatThrownBy(() -> reportService.handle(5, "DELETE"))
                .satisfies(e -> assertCustomCode(e, "400", "该举报已处理，请勿重复处理"));
        verify(reportMapper, never()).updateById(any(Report.class));
        verifyNoInteractions(blogService, activityService, commentService, userService);
    }

    @Test
    @DisplayName("handle DELETE（博客）：更新举报状态/结果/处理人/时间，删除违规博客，并回执作者与举报人")
    void handleDeleteBlogNotifiesOwnerAndReporter() {
        Report report = pending(5, 1, "博客", 7);
        when(reportMapper.selectById(5)).thenReturn(report);
        when(blogMapper.selectById(1)).thenReturn(blog(1, 8));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            reportService.handle(5, "DELETE");
        }

        assertThat(report.getStatus()).isEqualTo(1);
        assertThat(report.getHandleResult()).isEqualTo("DELETE");
        assertThat(report.getHandlerId()).isEqualTo(1);
        assertThat(report.getHandleTime()).isNotBlank();
        verify(reportMapper).updateById(report);
        verify(blogService).deleteById(1);
        verify(notificationService).createSystem(8, "博客", 1, "你发布的博客因违规已被管理员删除");
        verify(notificationService).createSystem(7, "博客", 1, "你的举报已处理：已删除违规内容");
        verifyNoInteractions(userService, activityService, commentService);
    }

    @Test
    @DisplayName("handle DELETE（评论）：module=评论 经 commentService 删除，作者回执文案为“你发布的评论…”")
    void handleDeleteCommentNotifiesCommentOwner() {
        Report report = pending(6, 3, "评论", 7);
        when(reportMapper.selectById(6)).thenReturn(report);
        when(commentMapper.selectById(3)).thenReturn(comment(3, 8));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            reportService.handle(6, "DELETE");
        }

        verify(commentService).deleteById(3);
        verify(notificationService).createSystem(8, "评论", 3, "你发布的评论因违规已被管理员删除");
        verify(notificationService).createSystem(7, "评论", 3, "你的举报已处理：已删除违规内容");
        verifyNoInteractions(blogService, activityService, userService);
    }

    @Test
    @DisplayName("handle IGNORE：不删除内容、不封禁，仅更新举报记录并回执举报人（含 IGNORE 也回执）")
    void handleIgnoreOnlyNotifiesReporter() {
        Report report = pending(5, 2, "活动", 7);
        when(reportMapper.selectById(5)).thenReturn(report);
        when(activityMapper.selectById(2)).thenReturn(activity(2, 8));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            reportService.handle(5, "IGNORE");
        }

        assertThat(report.getStatus()).isEqualTo(1);
        assertThat(report.getHandleResult()).isEqualTo("IGNORE");
        verify(reportMapper).updateById(report);
        verify(notificationService).createSystem(7, "活动", 2, "你的举报已处理：已核实，暂不处理");
        verify(notificationService, never()).createSystem(eq(8), anyString(), anyInt(), anyString());
        verifyNoInteractions(blogService, activityService, commentService, userService);
    }

    @Test
    @DisplayName("handle BAN（评论）：封禁评论作者并回执作者与举报人，不删除内容")
    void handleBanBansOwnerAndNotifies() {
        Report report = pending(5, 3, "评论", 7);
        when(reportMapper.selectById(5)).thenReturn(report);
        when(commentMapper.selectById(3)).thenReturn(comment(3, 8));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            reportService.handle(5, "BAN");
        }

        assertThat(report.getStatus()).isEqualTo(1);
        assertThat(report.getHandleResult()).isEqualTo("BAN");
        verify(userService).ban(8);
        verify(notificationService).createSystem(8, "评论", 3, "你的账号因发布违规内容已被封禁，如有异议请联系管理员");
        verify(notificationService).createSystem(7, "评论", 3, "你的举报已处理：已封禁违规账号");
        verifyNoInteractions(blogService, activityService, commentService);
    }

    @Test
    @DisplayName("handle BAN：内容无普通用户作者（ownerId=null）时明确拒绝（400），不更新举报、不封禁")
    void handleBanWithoutUserOwnerRejected() {
        Report report = pending(5, 2, "活动", 7);
        when(reportMapper.selectById(5)).thenReturn(report);
        when(activityMapper.selectById(2)).thenReturn(activity(2, null));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            assertThatThrownBy(() -> reportService.handle(5, "BAN"))
                    .satisfies(e -> assertCustomCode(e, "400", "该内容无可封禁的普通用户作者，BAN 不受支持"));
        }
        verify(reportMapper, never()).updateById(any(Report.class));
        verify(userService, never()).ban(anyInt());
        verifyNoInteractions(activityService, notificationService);
    }

    @Test
    @DisplayName("handle DELETE：内容无作者（ownerId=null）时仍删除内容，但不给作者发回执，仅回执举报人")
    void handleDeleteWithoutOwnerSkipsOwnerNotification() {
        Report report = pending(5, 2, "活动", 7);
        when(reportMapper.selectById(5)).thenReturn(report);
        when(activityMapper.selectById(2)).thenReturn(activity(2, null));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            reportService.handle(5, "DELETE");
        }

        verify(activityService).deleteById(2);
        verify(notificationService).createSystem(7, "活动", 2, "你的举报已处理：已删除违规内容");
        verify(notificationService, org.mockito.Mockito.times(1)).createSystem(any(), anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("handle：通知服务抛出异常被吞掉，处理结果仍正常落库并删除内容")
    void handleNotificationFailureSwallowed() {
        Report report = pending(5, 1, "博客", 7);
        when(reportMapper.selectById(5)).thenReturn(report);
        when(blogMapper.selectById(1)).thenReturn(blog(1, 8));
        doThrow(new RuntimeException("notify down"))
                .when(notificationService).createSystem(any(), anyString(), anyInt(), anyString());

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            reportService.handle(5, "DELETE");
        }

        verify(reportMapper).updateById(report);
        verify(blogService).deleteById(1);
        verify(notificationService, org.mockito.Mockito.times(2)).createSystem(any(), anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("handle：目标内容已被删除（selectById 返回 null）时 ownerId 视为 null；DELETE 仍更新举报并尝试删除")
    void handleDeleteWhenContentAlreadyGone() {
        Report report = pending(5, 1, "博客", 7);
        when(reportMapper.selectById(5)).thenReturn(report);
        when(blogMapper.selectById(1)).thenReturn(null);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            reportService.handle(5, "DELETE");
        }

        verify(reportMapper).updateById(report);
        verify(blogService).deleteById(1);
        verify(notificationService).createSystem(7, "博客", 1, "你的举报已处理：已删除违规内容");
    }
}
