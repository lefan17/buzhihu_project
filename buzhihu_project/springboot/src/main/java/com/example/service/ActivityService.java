package com.example.service;

import cn.hutool.core.date.DateUtil;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.dto.ActivityAddDTO;
import com.example.dto.ActivityUpdateDTO;
import com.example.entity.*;
import com.example.exception.CustomException;
import com.example.mapper.ActivityMapper;
import com.example.mapper.ActivitySignMapper;
import com.example.mapper.CollectMapper;
import com.example.mapper.CommentMapper;
import com.example.mapper.LikesMapper;
import com.example.mapper.NotificationMapper;
import com.example.mapper.ReportMapper;
import com.example.mapper.UserMapper;
import com.example.utils.HtmlUtils;
import com.example.utils.PageUtils;
import com.example.utils.TokenUtils;
import com.github.pagehelper.PageInfo;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Service;
import org.springframework.beans.BeanUtils;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 活动业务处理
 **/
@Service
public class ActivityService {

    @Resource
    private ActivityMapper activityMapper;

    @Resource
    ActivitySignService activitySignService;

    @Resource
    private ActivitySignMapper activitySignMapper;

    @Resource
    private LikesService likesService;

    @Resource
    private CollectService collectService;

    @Resource
    private CommentMapper commentMapper;

    @Resource
    private LikesMapper likesMapper;

    @Resource
    private CollectMapper collectMapper;

    @Resource
    private NotificationMapper notificationMapper;

    @Resource
    private ReportMapper reportMapper;

    @Resource
    private UserMapper userMapper;

    /**
     * 新增（写入活动归属人：普通用户强制本人；管理员必须显式选择作者用户）
     */
    @Transactional(rollbackFor = Exception.class)
    public Integer add(ActivityAddDTO dto) {
        Activity activity = new Activity();
        BeanUtils.copyProperties(dto, activity);
        validateActivity(activity);
        Account currentUser = TokenUtils.getCurrentUser();
        // admin 与 user 是两张表、id 会撞车：管理员/系统创建时绝不把 admin.id 写入 user_id，
        // 而是使用请求中显式选择的普通用户作者（userId），由 requireValidAuthor 校验。
        if (currentUser != null && RoleEnum.USER.name().equals(currentUser.getRole()) && currentUser.getId() != null) {
            activity.setUserId(currentUser.getId());
        } else {
            activity.setUserId(requireValidAuthor(dto.getUserId()));
        }
        activity.setReadCount(0);
        activity.setSignCount(0);
        activityMapper.insert(activity);
        return activity.getId();
    }

    /**
     * 校验管理员指定的作者：必须是存在的普通用户且未被封禁（status="1" 为封禁）。
     */
    private Integer requireValidAuthor(Integer userId) {
        if (userId == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "请选择作者");
        }
        User author = userMapper.selectById(userId);
        if (author == null || !RoleEnum.USER.name().equals(author.getRole())) {
            throw new CustomException(ResultCodeEnum.USER_NOT_EXIST_ERROR);
        }
        if ("1".equals(author.getStatus())) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "该作者已被封禁，请选择其他用户");
        }
        return userId;
    }

    /**
     * 删除（应用层级联清理报名/评论/点赞/收藏/通知/举报）
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(Integer id) {
        activitySignMapper.deleteByActivityId(id);
        commentMapper.deleteByFidAndModule(id, "活动");
        likesMapper.deleteByFidAndModule(id, "活动");
        collectMapper.deleteByFidAndModule(id, "活动");
        notificationMapper.deleteByFidAndModule("活动", id);
        reportMapper.deleteByFidAndModule("活动", id);
        activityMapper.deleteById(id);
    }

    /**
     * 批量删除
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteBatch(List<Integer> ids) {
        for (Integer id : ids) {
            this.deleteById(id);
        }
    }

    /**
     * 修改
     */
    public Integer updateById(ActivityUpdateDTO dto) {
        Activity dbActivity = activityMapper.selectById(dto.getId());
        if (dbActivity == null) {
            throw new CustomException(ResultCodeEnum.NOT_FOUND.code, "活动不存在");
        }
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())
                && !currentUser.getId().equals(dbActivity.getUserId())) {
            throw new CustomException(ResultCodeEnum.NO_AUTH);
        }
        Activity activity = new Activity();
        BeanUtils.copyProperties(dto, activity);
        if (currentUser != null && RoleEnum.USER.name().equals(currentUser.getRole())) {
            // 普通用户编辑不能转移归属
            activity.setUserId(null);
        } else if (dto.getUserId() != null) {
            // 管理员可在编辑时把归属改到另一个有效用户；不传 userId 则保持原归属
            activity.setUserId(requireValidAuthor(dto.getUserId()));
        } else {
            activity.setUserId(null);
        }
        validateActivity(activity);
        activityMapper.updateById(activity);
        return activity.getId();
    }

    private void validateActivity(Activity activity) {
        activity.setContent(HtmlUtils.sanitize(activity.getContent()));
        activity.setName(activity.getName().trim());
        try {
            LocalDate start = LocalDate.parse(activity.getStart());
            LocalDate end = LocalDate.parse(activity.getEnd());
            if (end.isBefore(start)) {
                throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "结束日期不能早于开始日期");
            }
        } catch (DateTimeParseException e) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "日期必须是有效的 yyyy-MM-dd");
        }
    }

    /**
     * 浏览量+1
     */
    public void updateReadCount(Integer id) {
        activityMapper.updateReadCount(id);
    }

    /**
     * 根据ID查询（P2-1：不存在时与博客详情一致返回 404，而不是 200 + data=null）
     */
    public Activity selectById(Integer id) {
        Activity activity = activityMapper.selectById(id);
        if (activity == null) {
            throw new CustomException(ResultCodeEnum.NOT_FOUND.code, "活动不存在");
        }
        this.setAct(activity, TokenUtils.getCurrentUser());
        return activity;
    }

    /**
     * 查询所有
     */
    public List<Activity> selectAll(Activity activity) {
        return activityMapper.selectAll(activity);
    }

    /**
     * 分页查询
     */
    public PageInfo<Activity> selectPage(Activity activity, Integer pageNum, Integer pageSize) {
        PageUtils.startPage(pageNum, pageSize);
        List<Activity> list = activityMapper.selectAll(activity);
        PageInfo<Activity> pageInfo = PageInfo.of(list);
        this.setActBatch(pageInfo.getList(), TokenUtils.getCurrentUser());
        return pageInfo;
    }

    /**
     * 装配活动状态与计数：isEnd / isSign / isLike / isCollect / likesCount / collectCount / signCount
     * 匿名用户 isLike/isCollect=false；end 为空或格式异常不抛 500。
     */
    private void setAct(Activity act, Account currentUser) {
        if (act == null) {
            return;
        }
        this.setActBatch(Collections.singletonList(act), currentUser);
    }

    /**
     * P2-3：批量装配活动状态与计数。报名数/点赞数/收藏数各一条 GROUP BY 查询，
     * 当前用户的报名/点赞/收藏状态各一条 IN 查询，替代原先每行 6 条查询的 N+1。
     */
    private void setActBatch(List<Activity> acts, Account currentUser) {
        if (acts == null || acts.isEmpty()) {
            return;
        }
        List<Integer> ids = acts.stream().map(Activity::getId).filter(Objects::nonNull)
                .distinct().collect(Collectors.toList());
        if (ids.isEmpty()) {
            for (Activity act : acts) {
                fillEndFlag(act);
                act.setIsSign(false);
                act.setIsLike(false);
                act.setIsCollect(false);
                act.setSignCount(0);
                act.setLikesCount(0);
                act.setCollectCount(0);
            }
            return;
        }
        Map<Integer, Integer> signCounts = activitySignService.countByActivityIds(ids);
        Map<Integer, Integer> likesCounts = likesService.countByFidsAndModule(ids, "活动");
        Map<Integer, Integer> collectCounts = collectService.countByFidsAndModule(ids, "活动");
        Integer uid = currentUser == null ? null : currentUser.getId();
        Set<Integer> signedIds = uid == null ? Collections.emptySet()
                : activitySignService.selectSignedActivityIds(uid, ids);
        Set<Integer> likedIds = uid == null ? Collections.emptySet()
                : likesService.selectFidsByUserAndModule(uid, "活动", ids);
        Set<Integer> collectedIds = uid == null ? Collections.emptySet()
                : collectService.selectFidsByUserAndModule(uid, "活动", ids);
        for (Activity act : acts) {
            fillEndFlag(act);
            Integer id = act.getId();
            act.setIsSign(id != null && signedIds.contains(id));
            act.setIsLike(id != null && likedIds.contains(id));
            act.setIsCollect(id != null && collectedIds.contains(id));
            act.setSignCount(getCount(signCounts, id));
            act.setLikesCount(getCount(likesCounts, id));
            act.setCollectCount(getCount(collectCounts, id));
        }
    }

    /**
     * 结束日期当天仍视为进行中（P1-4）；end 非标准日期时按“未结束”处理，避免列表整体报错。
     */
    private void fillEndFlag(Activity act) {
        boolean ended = false;
        try {
            if (act.getEnd() != null) {
                ended = LocalDate.parse(act.getEnd()).isBefore(LocalDate.now());
            }
        } catch (Exception ignored) {
        }
        act.setIsEnd(ended);
    }

    private int getCount(Map<Integer, Integer> counts, Integer id) {
        if (id == null || counts == null) {
            return 0;
        }
        return counts.getOrDefault(id, 0);
    }

    /**
     * 热门活动（P2-1：补齐点赞/收藏/报名/结束状态；P2-3：SQL 排序 + LIMIT）
     */
    public List<Activity> selectTop() {
        List<Activity> activityList = activityMapper.selectTop(2);
        this.setActBatch(activityList, TokenUtils.getCurrentUser());
        return activityList;
    }

    public PageInfo<Activity> selectUser(Activity activity, Integer pageNum, Integer pageSize) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            activity.setUserId(currentUser.getId());
        }
        PageUtils.startPage(pageNum, pageSize);
        List<Activity> list = activityMapper.selectUser(activity);
        PageInfo<Activity> pageInfo = PageInfo.of(list);
        this.setActBatch(pageInfo.getList(), currentUser);
        return pageInfo;
    }

    public PageInfo<Activity> selectLike(Activity activity, Integer pageNum, Integer pageSize) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            activity.setUserId(currentUser.getId());
        }
        PageUtils.startPage(pageNum, pageSize);
        List<Activity> list = activityMapper.selectLike(activity);
        PageInfo<Activity> pageInfo = PageInfo.of(list);
        this.setActBatch(pageInfo.getList(), currentUser);
        return pageInfo;
    }

    public PageInfo<Activity> selectCollect(Activity activity, Integer pageNum, Integer pageSize) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            activity.setUserId(currentUser.getId());
        }
        PageUtils.startPage(pageNum, pageSize);
        List<Activity> list = activityMapper.selectCollect(activity);
        PageInfo<Activity> pageInfo = PageInfo.of(list);
        this.setActBatch(pageInfo.getList(), currentUser);
        return pageInfo;
    }

    public PageInfo<Activity> selectComment(Activity activity, Integer pageNum, Integer pageSize) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            activity.setUserId(currentUser.getId());
        }
        PageUtils.startPage(pageNum, pageSize);
        List<Activity> list = activityMapper.selectComment(activity);
        PageInfo<Activity> pageInfo = PageInfo.of(list);
        this.setActBatch(pageInfo.getList(), currentUser);
        return pageInfo;
    }
}
