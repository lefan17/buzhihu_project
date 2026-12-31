package com.example.service;

import com.example.entity.Blog;
import com.example.entity.Category;
import com.example.entity.Notice;
import com.example.entity.Report;
import com.example.exception.CustomException;
import com.example.mapper.ActivityMapper;
import com.example.mapper.BlogMapper;
import com.example.mapper.CategoryMapper;
import com.example.mapper.CommentMapper;
import com.example.mapper.NoticeMapper;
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
import org.springframework.dao.DuplicateKeyException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * P2-5 / P2-4 回归测试：
 * - 公告新增/修改：非空校验 + 存在性校验（404）+ 去首尾空白；
 * - 分类修改：存在性校验（404）+ 名称非空白；
 * - 举报并发重复：唯一键冲突（DuplicateKeyException）转成友好业务提示 400。
 */
@ExtendWith(MockitoExtension.class)
class ManageValidationAndReportTest {

    @Mock NoticeMapper noticeMapper;
    @Mock CategoryMapper categoryMapper;
    @Mock BlogMapper blogMapper;
    @Mock ReportMapper reportMapper;
    @Mock ActivityMapper activityMapper;
    @Mock CommentMapper commentMapper;
    @Mock BlogService blogService;
    @Mock ActivityService activityService;
    @Mock CommentService commentService;
    @Mock UserService userService;
    @Mock NotificationService notificationService;

    @InjectMocks NoticeService noticeService;
    @InjectMocks CategoryService categoryService;
    @InjectMocks ReportService reportService;

    private static void assertCustomCode(Throwable e, String code, String msgPart) {
        assertThat(e).isInstanceOf(CustomException.class);
        CustomException ce = (CustomException) e;
        assertThat(ce.getCode()).isEqualTo(code);
        assertThat(ce.getMsg()).contains(msgPart);
    }

    // ---------- NoticeService ----------

    @Test
    @DisplayName("P2-5 公告新增：标题为空白 → 400，不写库")
    void noticeAddBlankTitleRejected() {
        Notice notice = new Notice();
        notice.setTitle("   ");
        notice.setContent("正文");

        assertThatThrownBy(() -> noticeService.add(notice))
                .satisfies(e -> assertCustomCode(e, "400", "公告标题不能为空"));

        verifyNoInteractions(noticeMapper);
    }

    @Test
    @DisplayName("P2-5 公告新增：内容为空白 → 400，不写库")
    void noticeAddBlankContentRejected() {
        Notice notice = new Notice();
        notice.setTitle("标题");
        notice.setContent("");

        assertThatThrownBy(() -> noticeService.add(notice))
                .satisfies(e -> assertCustomCode(e, "400", "公告内容不能为空"));

        verifyNoInteractions(noticeMapper);
    }

    @Test
    @DisplayName("P2-5 公告新增：标题/内容去首尾空白，填充创建时间与创建人")
    void noticeAddTrimsAndFillsMeta() {
        Notice notice = new Notice();
        notice.setTitle("  系统公告  ");
        notice.setContent("  内容正文  ");

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            noticeService.add(notice);
        }

        ArgumentCaptor<Notice> captor = ArgumentCaptor.forClass(Notice.class);
        verify(noticeMapper).insert(captor.capture());
        Notice saved = captor.getValue();
        assertThat(saved.getTitle()).isEqualTo("系统公告");
        assertThat(saved.getContent()).isEqualTo("内容正文");
        assertThat(saved.getTime()).isNotBlank();
    }

    @Test
    @DisplayName("P2-5 公告修改：目标不存在 → 404 公告不存在，不执行更新")
    void noticeUpdateMissingReturnsNotFound() {
        Notice notice = new Notice();
        notice.setId(999);
        notice.setTitle("新标题");
        when(noticeMapper.selectById(999)).thenReturn(null);

        assertThatThrownBy(() -> noticeService.updateById(notice))
                .satisfies(e -> assertCustomCode(e, "404", "公告不存在"));

        verify(noticeMapper, never()).updateById(any(Notice.class));
    }

    @Test
    @DisplayName("P2-5 公告修改：传空白内容 → 400，不执行更新")
    void noticeUpdateBlankContentRejected() {
        Notice notice = new Notice();
        notice.setId(1);
        notice.setContent("   ");
        when(noticeMapper.selectById(1)).thenReturn(new Notice());

        assertThatThrownBy(() -> noticeService.updateById(notice))
                .satisfies(e -> assertCustomCode(e, "400", "公告内容不能为空"));

        verify(noticeMapper, never()).updateById(any(Notice.class));
    }

    @Test
    @DisplayName("P2-5 公告修改：未传标题也未传内容 → 400 至少需要修改标题或内容")
    void noticeUpdateWithoutFieldsRejected() {
        Notice notice = new Notice();
        notice.setId(1);
        when(noticeMapper.selectById(1)).thenReturn(new Notice());

        assertThatThrownBy(() -> noticeService.updateById(notice))
                .satisfies(e -> assertCustomCode(e, "400", "至少需要修改标题或内容"));

        verify(noticeMapper, never()).updateById(any(Notice.class));
    }

    // ---------- CategoryService ----------

    @Test
    @DisplayName("P2-5 分类修改：目标不存在 → 404 分类不存在，不执行更新")
    void categoryUpdateMissingReturnsNotFound() {
        Category category = new Category();
        category.setId(999);
        category.setName("技术");
        when(categoryMapper.selectById(999)).thenReturn(null);

        assertThatThrownBy(() -> categoryService.updateById(category))
                .satisfies(e -> assertCustomCode(e, "404", "分类不存在"));

        verify(categoryMapper, never()).updateById(any(Category.class));
    }

    @Test
    @DisplayName("P2-5 分类修改：名称为空白 → 400 分类名称不能为空")
    void categoryUpdateBlankNameRejected() {
        Category category = new Category();
        category.setId(1);
        category.setName("  ");
        when(categoryMapper.selectById(1)).thenReturn(new Category());

        assertThatThrownBy(() -> categoryService.updateById(category))
                .satisfies(e -> assertCustomCode(e, "400", "分类名称不能为空"));

        verify(categoryMapper, never()).updateById(any(Category.class));
    }

    @Test
    @DisplayName("P2-5 分类修改：名称去首尾空白后更新")
    void categoryUpdateTrimsName() {
        Category category = new Category();
        category.setId(1);
        category.setName("  技术  ");
        when(categoryMapper.selectById(1)).thenReturn(new Category());

        categoryService.updateById(category);

        assertThat(category.getName()).isEqualTo("技术");
        verify(categoryMapper).updateById(category);
    }

    // ---------- ReportService ----------

    @Test
    @DisplayName("P2-4 举报并发重复：唯一键冲突（DuplicateKeyException）转成 400 你已举报该内容，请勿重复举报")
    void reportDuplicateKeyTranslatedToFriendlyError() {
        Report report = new Report();
        report.setModule("博客");
        report.setFid(1);
        report.setReason("违规");
        when(blogMapper.selectById(1)).thenReturn(new Blog());
        when(reportMapper.countPendingByUserAndTarget(7, "博客", 1)).thenReturn(0);
        doThrow(new DuplicateKeyException("Duplicate entry for key 'uk_report_pending'"))
                .when(reportMapper).insert(any(Report.class));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));

            assertThatThrownBy(() -> reportService.add(report))
                    .satisfies(e -> assertCustomCode(e, "400", "你已举报该内容，请勿重复举报"));
        }
    }
}
