package com.example.service;

import com.example.entity.Activity;
import com.example.entity.Blog;
import com.example.entity.Collect;
import com.example.entity.Follow;
import com.example.entity.Likes;
import com.example.entity.User;
import com.example.exception.CustomException;
import com.example.mapper.ActivityMapper;
import com.example.mapper.BlogMapper;
import com.example.mapper.CollectMapper;
import com.example.mapper.FollowMapper;
import com.example.mapper.LikesMapper;
import com.example.mapper.UserMapper;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P1-3 回归测试：关注/点赞/收藏的目标与模块校验，脏数据不再入库。
 */
@ExtendWith(MockitoExtension.class)
class FollowLikesCollectValidationTest {

    @Mock FollowMapper followMapper;
    @Mock UserMapper userMapper;
    @Mock LikesMapper likesMapper;
    @Mock CollectMapper collectMapper;
    @Mock BlogMapper blogMapper;
    @Mock ActivityMapper activityMapper;
    @Mock NotificationService notificationService;

    @InjectMocks FollowService followService;
    @InjectMocks LikesService likesService;
    @InjectMocks CollectService collectService;

    private static void assertCode(Throwable e, String code, String msgPart) {
        assertThat(e).isInstanceOf(CustomException.class);
        CustomException ce = (CustomException) e;
        assertThat(ce.getCode()).isEqualTo(code);
        assertThat(ce.getMsg()).contains(msgPart);
    }

    private static MockedStatic<TokenUtils> loginAs(int userId, String role) {
        MockedStatic<TokenUtils> mocked = Mockito.mockStatic(TokenUtils.class);
        mocked.when(TokenUtils::getCurrentUser).thenReturn(JwtTestSupport.principal(userId, role));
        return mocked;
    }

    // ---------- Follow ----------

    @Test
    @DisplayName("follow：不能关注自己 / 目标不存在 / 目标是管理员——均被拒且不写库")
    void followRejectsSelfMissingAndNonUserTarget() {
        try (MockedStatic<TokenUtils> mocked = loginAs(1, "USER")) {
            Follow self = new Follow();
            self.setFollowId(1);
            assertThatThrownBy(() -> followService.set(self))
                    .satisfies(e -> assertCode(e, "400", "不能关注自己"));

            Follow missing = new Follow();
            missing.setFollowId(999);
            when(userMapper.selectById(999)).thenReturn(null);
            assertThatThrownBy(() -> followService.set(missing))
                    .satisfies(e -> assertCode(e, "5004", "用户不存在"));

            User adminRoleUser = JwtTestSupport.user(2, 0);
            adminRoleUser.setRole("ADMIN");
            when(userMapper.selectById(2)).thenReturn(adminRoleUser);
            Follow adminTarget = new Follow();
            adminTarget.setFollowId(2);
            assertThatThrownBy(() -> followService.set(adminTarget))
                    .satisfies(e -> assertCode(e, "5004", "用户不存在"));

            verify(followMapper, never()).insert(any());
        }
    }

    @Test
    @DisplayName("follow：目标为用户且未关注过时写入，userId 强制为当前登录用户")
    void followValidTargetInserts() {
        try (MockedStatic<TokenUtils> mocked = loginAs(1, "USER")) {
            when(userMapper.selectById(2)).thenReturn(JwtTestSupport.user(2, 0));
            when(followMapper.selectByUserAndFollow(1, 2)).thenReturn(null);
            Follow follow = new Follow();
            follow.setFollowId(2);

            followService.set(follow);

            ArgumentCaptor<Follow> captor = ArgumentCaptor.forClass(Follow.class);
            verify(followMapper).insert(captor.capture());
            assertThat(captor.getValue().getUserId()).isEqualTo(1);
            assertThat(captor.getValue().getFollowId()).isEqualTo(2);
        }
    }

    // ---------- Likes ----------

    @Test
    @DisplayName("likes：空对象→400；非法模块→400；博客不存在→404；活动不存在→5010；均不写库")
    void likesRejectsInvalidInputAndMissingTargets() {
        try (MockedStatic<TokenUtils> mocked = loginAs(1, "USER")) {
            Likes empty = new Likes();
            assertThatThrownBy(() -> likesService.set(empty))
                    .satisfies(e -> assertCode(e, "400", "参数异常"));

            Likes badModule = new Likes();
            badModule.setFid(999);
            badModule.setModule("不存在");
            assertThatThrownBy(() -> likesService.set(badModule))
                    .satisfies(e -> assertCode(e, "400", "不支持的点赞模块"));

            Likes missingBlog = new Likes();
            missingBlog.setFid(999);
            missingBlog.setModule("博客");
            when(blogMapper.selectById(999)).thenReturn(null);
            assertThatThrownBy(() -> likesService.set(missingBlog))
                    .satisfies(e -> assertCode(e, "404", "博客不存在"));

            Likes missingActivity = new Likes();
            missingActivity.setFid(999);
            missingActivity.setModule("活动");
            when(activityMapper.selectById(999)).thenReturn(null);
            assertThatThrownBy(() -> likesService.set(missingActivity))
                    .satisfies(e -> assertCode(e, "5010", "活动不存在"));

            verify(likesMapper, never()).insert(any());
        }
    }

    @Test
    @DisplayName("likes：合法博客点赞写入，userId 强制为当前登录用户")
    void likesValidBlogInserts() {
        try (MockedStatic<TokenUtils> mocked = loginAs(1, "USER")) {
            Blog blog = new Blog();
            blog.setId(3);
            when(blogMapper.selectById(3)).thenReturn(blog);
            when(likesMapper.selectUserLikes(any(Likes.class))).thenReturn(null);
            Likes likes = new Likes();
            likes.setFid(3);
            likes.setModule("博客");
            likes.setUserId(999); // 请求体伪造 userId 应被覆盖

            likesService.set(likes);

            ArgumentCaptor<Likes> captor = ArgumentCaptor.forClass(Likes.class);
            verify(likesMapper).insert(captor.capture());
            assertThat(captor.getValue().getUserId()).isEqualTo(1);
            verify(notificationService).onLike(any(Likes.class));
        }
    }

    // ---------- Collect ----------

    @Test
    @DisplayName("collect：空对象→400；非法模块→400；博客不存在→404；活动不存在→5010；均不写库")
    void collectRejectsInvalidInputAndMissingTargets() {
        try (MockedStatic<TokenUtils> mocked = loginAs(1, "USER")) {
            Collect empty = new Collect();
            assertThatThrownBy(() -> collectService.set(empty))
                    .satisfies(e -> assertCode(e, "400", "参数异常"));

            Collect badModule = new Collect();
            badModule.setFid(999);
            badModule.setModule("不存在");
            assertThatThrownBy(() -> collectService.set(badModule))
                    .satisfies(e -> assertCode(e, "400", "不支持的收藏模块"));

            Collect missingBlog = new Collect();
            missingBlog.setFid(999);
            missingBlog.setModule("博客");
            when(blogMapper.selectById(999)).thenReturn(null);
            assertThatThrownBy(() -> collectService.set(missingBlog))
                    .satisfies(e -> assertCode(e, "404", "博客不存在"));

            Collect missingActivity = new Collect();
            missingActivity.setFid(999);
            missingActivity.setModule("活动");
            when(activityMapper.selectById(999)).thenReturn(null);
            assertThatThrownBy(() -> collectService.set(missingActivity))
                    .satisfies(e -> assertCode(e, "5010", "活动不存在"));

            verify(collectMapper, never()).insert(any());
        }
    }

    @Test
    @DisplayName("collect：合法活动收藏写入，userId 强制为当前登录用户")
    void collectValidActivityInserts() {
        try (MockedStatic<TokenUtils> mocked = loginAs(1, "USER")) {
            Activity activity = new Activity();
            activity.setId(4);
            when(activityMapper.selectById(4)).thenReturn(activity);
            when(collectMapper.selectUserCollect(any(Collect.class))).thenReturn(null);
            Collect collect = new Collect();
            collect.setFid(4);
            collect.setModule("活动");
            collect.setUserId(999);

            collectService.set(collect);

            ArgumentCaptor<Collect> captor = ArgumentCaptor.forClass(Collect.class);
            verify(collectMapper).insert(captor.capture());
            assertThat(captor.getValue().getUserId()).isEqualTo(1);
            verify(notificationService).onCollect(any(Collect.class));
        }
    }
}
