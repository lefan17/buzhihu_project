package com.example.service;

import com.example.common.enums.ResultCodeEnum;
import com.example.dto.ActivityAddDTO;
import com.example.dto.ActivityUpdateDTO;
import com.example.entity.Activity;
import com.example.entity.User;
import com.example.exception.CustomException;
import com.example.mapper.ActivityMapper;
import com.example.mapper.ActivitySignMapper;
import com.example.mapper.CollectMapper;
import com.example.mapper.CommentMapper;
import com.example.mapper.LikesMapper;
import com.example.mapper.NotificationMapper;
import com.example.mapper.ReportMapper;
import com.example.mapper.UserMapper;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * ActivityService 单元测试（Mockito mock Mapper，调用真实 Service 逻辑，不依赖 MySQL）。
 * 验证点：方案甲——活动写操作（新增/编辑/删除/批量删除）仅管理员可执行（服务层 403 兜底），普通用户与匿名调用一律拒绝；
 * 管理员发布必须显式选择有效普通用户作者（避免与 admin 表同号误伤），编辑可改归属、不传则保持原归属；
 * 名称 trim / 内容 XSS 清洗 / 计数器初始化；日期合法性校验；删除时级联清理报名/评论/点赞/收藏/通知/举报。
 */
@ExtendWith(MockitoExtension.class)
class ActivityServiceTest {

    @Mock
    private ActivityMapper activityMapper;
    @Mock
    private ActivitySignMapper activitySignMapper;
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
    @Mock
    private UserMapper userMapper;

    @InjectMocks
    private ActivityService activityService;

    private static void assertCustomCode(Throwable e, String code, String msgPart) {
        assertThat(e).isInstanceOf(CustomException.class);
        CustomException ce = (CustomException) e;
        assertThat(ce.getCode()).isEqualTo(code);
        assertThat(ce.getMsg()).contains(msgPart);
    }

    private ActivityAddDTO addDto(String name, String start, String end, String content) {
        ActivityAddDTO dto = new ActivityAddDTO();
        dto.setName(name);
        dto.setStart(start);
        dto.setEnd(end);
        dto.setContent(content);
        dto.setDescr("简介");
        dto.setMaxCount(10);
        return dto;
    }

    // ---------- 新增 ----------

    @Test
    @DisplayName("add：管理员创建时写入所选 userId、readCount/signCount 归零、name 去空白、content 经 XSS 清洗")
    void addByAdminSetsOwnerAndSanitizes() {
        ActivityAddDTO dto = addDto("  周末活动  ", "2026-01-01", "2026-01-02",
                "<p>活动介绍</p><script>alert(1)</script>");
        dto.setUserId(7);
        User author = new User();
        author.setId(7);
        author.setRole("USER");
        author.setStatus("0");
        when(userMapper.selectById(7)).thenReturn(author);
        doAnswer(inv -> {
            Activity a = inv.getArgument(0);
            a.setId(50);
            return 1;
        }).when(activityMapper).insert(any(Activity.class));

        Integer id;
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            id = activityService.add(dto);
        }

        assertThat(id).isEqualTo(50);
        ArgumentCaptor<Activity> captor = ArgumentCaptor.forClass(Activity.class);
        verify(activityMapper).insert(captor.capture());
        Activity saved = captor.getValue();
        assertThat(saved.getName()).isEqualTo("周末活动");
        assertThat(saved.getUserId()).isEqualTo(7);
        assertThat(saved.getReadCount()).isZero();
        assertThat(saved.getSignCount()).isZero();
        assertThat(saved.getContent()).contains("<p>活动介绍</p>").doesNotContain("<script");
        assertThat(saved.getContent()).isEqualTo(HtmlUtils.sanitize(dto.getContent()));
    }

    @Test
    @DisplayName("add：管理员创建活动必须提供作者 userId，成功时写入所选普通用户（不写 admin.id）")
    void addByAdminUsesSelectedAuthor() {
        ActivityAddDTO dto = addDto("官方活动", "2026-05-01", "2026-05-01", "内容");
        dto.setUserId(8);
        User author = new User();
        author.setId(8);
        author.setRole("USER");
        author.setStatus("0");
        when(userMapper.selectById(8)).thenReturn(author);
        doAnswer(inv -> {
            Activity a = inv.getArgument(0);
            a.setId(51);
            return 1;
        }).when(activityMapper).insert(any(Activity.class));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            activityService.add(dto);
        }

        ArgumentCaptor<Activity> captor = ArgumentCaptor.forClass(Activity.class);
        verify(activityMapper).insert(captor.capture());
        assertThat(captor.getValue().getUserId()).isEqualTo(8);
    }

    @Test
    @DisplayName("add：管理员创建活动未选作者（userId 为空）抛 400 请选择作者，不执行 insert")
    void addByAdminWithoutAuthorRejected() {
        ActivityAddDTO dto = addDto("官方活动", "2026-05-01", "2026-05-01", "内容");
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            assertThatThrownBy(() -> activityService.add(dto))
                    .isInstanceOf(CustomException.class)
                    .satisfies(e -> {
                        CustomException ce = (CustomException) e;
                        assertThat(ce.getCode()).isEqualTo("400");
                        assertThat(ce.getMsg()).contains("请选择作者");
                    });
        }
        verifyNoInteractions(activityMapper);
    }

    @Test
    @DisplayName("add：管理员选择不存在/被封禁用户作为作者均被拒绝，不执行 insert")
    void addByAdminRejectsInvalidAuthor() {
        ActivityAddDTO missing = addDto("活动", "2026-05-01", "2026-05-01", "内容");
        missing.setUserId(999999);
        ActivityAddDTO banned = addDto("活动", "2026-05-01", "2026-05-01", "内容");
        banned.setUserId(9);
        User bannedUser = new User();
        bannedUser.setId(9);
        bannedUser.setRole("USER");
        bannedUser.setStatus("1");
        when(userMapper.selectById(999999)).thenReturn(null);
        when(userMapper.selectById(9)).thenReturn(bannedUser);
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            assertThatThrownBy(() -> activityService.add(missing))
                    .satisfies(e -> assertCustomCode(e, "5004", "用户不存在"));
            assertThatThrownBy(() -> activityService.add(banned))
                    .isInstanceOf(CustomException.class)
                    .satisfies(e -> assertThat(((CustomException) e).getMsg()).contains("封禁"));
        }
        verifyNoInteractions(activityMapper);
    }

    @Test
    @DisplayName("add：普通用户即使伪造 userId 仍被服务层 403 拒绝，不查作者、不写库")
    void addByUserRejectedEvenWithSpoofedAuthor() {
        ActivityAddDTO dto = addDto("用户活动", "2026-05-01", "2026-05-01", "内容");
        dto.setUserId(8);
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> activityService.add(dto))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verifyNoInteractions(activityMapper, userMapper);
    }

    @Test
    @DisplayName("add：未登录（无当前用户）直接调用服务层被 403 拒绝，不写库")
    void addByAnonymousRejectedWith403() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(null);
            assertThatThrownBy(() -> activityService.add(addDto("活动", "2026-05-01", "2026-05-01", "内容")))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verifyNoInteractions(activityMapper, userMapper);
    }

    @Test
    @DisplayName("add：结束日期早于开始日期被拒（400 结束日期不能早于开始日期），不执行 insert")
    void addRejectsEndBeforeStart() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            assertThatThrownBy(() -> activityService.add(addDto("活动", "2026-02-10", "2026-02-09", "内容")))
                    .satisfies(e -> assertCustomCode(e, "400", "结束日期不能早于开始日期"));
        }
        verify(activityMapper, never()).insert(any(Activity.class));
    }

    @Test
    @DisplayName("add：日期格式非法（2026-13-40 / 2026/01/01）被拒（400 日期必须是有效的 yyyy-MM-dd）")
    void addRejectsInvalidDate() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));

            assertThatThrownBy(() -> activityService.add(addDto("活动", "2026-13-40", "2026-12-31", "内容")))
                    .satisfies(e -> assertCustomCode(e, "400", "日期必须是有效的 yyyy-MM-dd"));
            assertThatThrownBy(() -> activityService.add(addDto("活动", "2026/01/01", "2026-12-31", "内容")))
                    .satisfies(e -> assertCustomCode(e, "400", "日期必须是有效的 yyyy-MM-dd"));
        }
        verify(activityMapper, never()).insert(any(Activity.class));
    }

    // ---------- 编辑：归属权 ----------

    private Activity existing(Integer id, Integer userId) {
        Activity a = new Activity();
        a.setId(id);
        a.setUserId(userId);
        a.setName("原活动");
        return a;
    }

    private ActivityUpdateDTO updateDto(Integer id) {
        ActivityUpdateDTO dto = new ActivityUpdateDTO();
        dto.setId(id);
        dto.setName("  新活动名 ");
        dto.setStart("2026-03-01");
        dto.setEnd("2026-03-02");
        dto.setContent("<p>新内容</p><script>bad()</script>");
        dto.setMaxCount(20);
        return dto;
    }

    @Test
    @DisplayName("updateById：普通用户修改自己的活动被服务层 403 拒绝，不查活动、不执行 update")
    void userUpdateOwnActivityRejectedWith403() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> activityService.updateById(updateDto(10)))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verifyNoInteractions(activityMapper, userMapper);
    }

    @Test
    @DisplayName("updateById：普通用户修改他人活动同样被 403 拒绝（权限判定先于查库），不执行 update")
    void userCannotUpdateOthersActivity() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> activityService.updateById(updateDto(10)))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verifyNoInteractions(activityMapper, userMapper);
    }

    @Test
    @DisplayName("updateById：管理员可修改任意用户的活动，内容清洗、名称 trim 后更新")
    void adminCanUpdateAnyActivity() {
        when(activityMapper.selectById(10)).thenReturn(existing(10, 8));

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            assertThat(activityService.updateById(updateDto(10))).isEqualTo(10);
        }
        ArgumentCaptor<Activity> captor = ArgumentCaptor.forClass(Activity.class);
        verify(activityMapper).updateById(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo(10);
        assertThat(captor.getValue().getName()).isEqualTo("新活动名");
        assertThat(captor.getValue().getContent()).doesNotContain("<script");
    }

    @Test
    @DisplayName("updateById：管理员编辑不传 userId 时保持原归属（userId 传 null，不查用户）")
    void adminUpdateWithoutAuthorKeepsOwnership() {
        when(activityMapper.selectById(10)).thenReturn(existing(10, 8));
        ActivityUpdateDTO dto = updateDto(10);
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            activityService.updateById(dto);
        }
        ArgumentCaptor<Activity> captor = ArgumentCaptor.forClass(Activity.class);
        verify(activityMapper).updateById(captor.capture());
        assertThat(captor.getValue().getUserId()).isNull();
        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("updateById：管理员编辑可把活动归属改到另一个有效用户")
    void adminUpdateCanReassignAuthor() {
        when(activityMapper.selectById(10)).thenReturn(existing(10, 8));
        User author = new User();
        author.setId(9);
        author.setRole("USER");
        author.setStatus("0");
        when(userMapper.selectById(9)).thenReturn(author);
        ActivityUpdateDTO dto = updateDto(10);
        dto.setUserId(9);
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            activityService.updateById(dto);
        }
        ArgumentCaptor<Activity> captor = ArgumentCaptor.forClass(Activity.class);
        verify(activityMapper).updateById(captor.capture());
        assertThat(captor.getValue().getUserId()).isEqualTo(9);
    }

    @Test
    @DisplayName("updateById：活动不存在时抛 404 活动不存在，不执行 update")
    void updateMissingActivityThrows404() {
        when(activityMapper.selectById(10)).thenReturn(null);

        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            assertThatThrownBy(() -> activityService.updateById(updateDto(10)))
                    .satisfies(e -> assertCustomCode(e, "404", "活动不存在"));
        }
        verify(activityMapper, never()).updateById(any(Activity.class));
    }

    // ---------- 删除级联 ----------

    @Test
    @DisplayName("deleteById：管理员删除时级联清理报名、评论、点赞、收藏、通知、举报后删除活动主记录")
    void deleteByIdCascadesAllRelatedData() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            activityService.deleteById(5);
        }

        verify(activitySignMapper).deleteByActivityId(5);
        verify(commentMapper).deleteByFidAndModule(5, "活动");
        verify(likesMapper).deleteByFidAndModule(5, "活动");
        verify(collectMapper).deleteByFidAndModule(5, "活动");
        verify(notificationMapper).deleteByFidAndModule("活动", 5);
        verify(reportMapper).deleteByFidAndModule("活动", 5);
        verify(activityMapper).deleteById(5);
        verify(activityMapper, never()).updateById(any(Activity.class));
    }

    @Test
    @DisplayName("deleteById：普通用户调用被 403 拒绝，不执行任何级联删除")
    void userDeleteRejectedWith403() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> activityService.deleteById(5))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verifyNoInteractions(activityMapper, activitySignMapper, commentMapper, likesMapper,
                collectMapper, notificationMapper, reportMapper);
    }

    @Test
    @DisplayName("deleteById：未登录（无当前用户）直接调用服务层被 403 拒绝")
    void anonymousDeleteRejectedWith403() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(null);
            assertThatThrownBy(() -> activityService.deleteById(5))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verifyNoInteractions(activityMapper, activitySignMapper);
    }

    @Test
    @DisplayName("deleteBatch：普通用户调用被 403 拒绝，不执行任何级联删除")
    void userBatchDeleteRejectedWith403() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(7, "USER"));
            assertThatThrownBy(() -> activityService.deleteBatch(Arrays.asList(1, 2)))
                    .satisfies(e -> assertCustomCode(e, ResultCodeEnum.NO_AUTH.code, "无权限操作"));
        }
        verifyNoInteractions(activityMapper, activitySignMapper);
    }

    @Test
    @DisplayName("deleteBatch：管理员批量删除逐个级联清理")
    void adminBatchDeleteCascadesEach() {
        try (MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class)) {
            mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(1, "ADMIN"));
            activityService.deleteBatch(Arrays.asList(1, 2));
        }
        verify(activitySignMapper).deleteByActivityId(1);
        verify(activitySignMapper).deleteByActivityId(2);
        verify(activityMapper).deleteById(1);
        verify(activityMapper).deleteById(2);
        verify(activityMapper, never()).deleteById(3);
    }

    @Test
    @DisplayName("updateReadCount：委托 Mapper 原子自增")
    void updateReadCountDelegates() {
        activityService.updateReadCount(5);

        verify(activityMapper).updateReadCount(5);
        verify(activityMapper, never()).selectById(anyInt());
        verify(activityMapper, never()).deleteById(anyInt());
    }
}
