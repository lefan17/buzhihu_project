package com.example.service;

import com.example.utils.PageUtils;

import cn.hutool.core.date.DateUtil;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.dto.IdCountDTO;
import com.example.entity.Account;
import com.example.entity.ActivitySign;
import com.example.exception.CustomException;
import com.example.entity.Activity;
import com.example.mapper.ActivityMapper;
import com.example.mapper.ActivitySignMapper;
import com.example.utils.TokenUtils;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ActivitySignService {

    @Resource
    ActivitySignMapper activitySignMapper;

    @Resource
    ActivityMapper activityMapper;

    @Resource
    NotificationService notificationService;

    /**
     * 报名：校验活动存在/未结束/未重复报名，原子占用名额后落库。
     * 唯一键 uk_activity_user 兜底并发重复；任何一步失败同事务回滚。
     */
    @Transactional(rollbackFor = Exception.class)
    public void add(ActivitySign activitySign) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (currentUser == null || currentUser.getId() == null) {
            throw new CustomException(ResultCodeEnum.USER_NOT_LOGIN);
        }
        Activity activity = activityMapper.selectById(activitySign.getActivityId());
        if (activity == null) {
            throw new CustomException(ResultCodeEnum.ACTIVITY_NOT_EXIST);
        }
        // 活动是否已结束
        boolean ended = false;
        try {
            if (activity.getEnd() != null) {
                // P1-4：结束日期当天仍可报名，次日起才判定已结束
                ended = LocalDate.parse(activity.getEnd()).isBefore(LocalDate.now());
            }
        } catch (Exception ignored) {
        }
        if (ended) {
            throw new CustomException(ResultCodeEnum.ACTIVITY_ENDED);
        }
        // 是否已报名
        ActivitySign as = this.selectByActivityIdAndUserId(activitySign.getActivityId(), currentUser.getId());
        if (as != null) {
            throw new CustomException(ResultCodeEnum.ACTIVITY_SIGN_ERROR);
        }
        // 原子占用名额：已满返回 0（并发安全，避免超卖）
        int reserved = activityMapper.incrementSignCount(activitySign.getActivityId());
        if (reserved == 0) {
            throw new CustomException(ResultCodeEnum.ACTIVITY_FULL);
        }
        activitySign.setUserId(currentUser.getId());
        activitySign.setTime(DateUtil.now());
        try {
            activitySignMapper.insert(activitySign);
        } catch (DuplicateKeyException e) {
            // 并发下重复报名，唯一键兜底，回滚已占用名额
            throw new CustomException(ResultCodeEnum.ACTIVITY_SIGN_ERROR);
        }
        // 站内通知：通知活动创建人（通知失败不影响报名主流程）
        try {
            notificationService.onSign(activitySign);
        } catch (Exception e) {
            // ignore
        }
    }

    public ActivitySign selectByActivityIdAndUserId(Integer actId, Integer userId) {
        return activitySignMapper.selectByActivityIdAndUserId(actId, userId);
    }

    public int countByActivityId(Integer activityId) {
        return activitySignMapper.countByActivityId(activityId);
    }

    /**
     * P2-3：批量统计多个活动的报名数（activityId -> 数量；无记录的不在 Map 中）
     */
    public Map<Integer, Integer> countByActivityIds(List<Integer> activityIds) {
        if (activityIds == null || activityIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Integer, Integer> map = new HashMap<>();
        List<IdCountDTO> rows = activitySignMapper.countByActivityIds(activityIds);
        if (rows != null) {
            for (IdCountDTO row : rows) {
                if (row != null && row.getId() != null) {
                    map.put(row.getId(), row.getCnt() == null ? 0 : row.getCnt());
                }
            }
        }
        return map;
    }

    /**
     * P2-3：某用户在一批活动中已报名的 activityId 集合
     */
    public Set<Integer> selectSignedActivityIds(Integer userId, List<Integer> activityIds) {
        if (userId == null || activityIds == null || activityIds.isEmpty()) {
            return Collections.emptySet();
        }
        List<Integer> list = activitySignMapper.selectActivityIdsByUser(userId, activityIds);
        return list == null ? Collections.emptySet() : new HashSet<>(list);
    }

    public PageInfo<ActivitySign> selectPage(ActivitySign activitySign, Integer pageNum, Integer pageSize) {
        PageUtils.startPage(pageNum, pageSize);
        List<ActivitySign> list = activitySignMapper.selectAll(activitySign);
        return PageInfo.of(list);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteById(Integer id) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (!RoleEnum.ADMIN.name().equals(currentUser.getRole())) {
            throw new CustomException(ResultCodeEnum.NO_AUTH);
        }
        ActivitySign sign = id == null ? null : activitySignMapper.selectById(id);
        if (sign == null) {
            return;
        }
        int rows = activitySignMapper.deleteById(id);
        // F-02：仅当确实删除了 1 行时才回补名额，避免空删/重复删造成 sign_count 漂移
        if (rows > 0) {
            activityMapper.decrementSignCount(sign.getActivityId());
        }
    }

    /**
     * 当前用户取消某活动的报名（同事务回补名额）
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteByActivityId(Integer activityId) {
        Account currentUser = TokenUtils.getCurrentUser();
        ActivitySign sign = this.selectByActivityIdAndUserId(activityId, currentUser.getId());
        if (sign != null) {
            int rows = activitySignMapper.deleteById(sign.getId());
            if (rows > 0) {
                activityMapper.decrementSignCount(activityId);
            }
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteBatch(List<Integer> ids) {
        for (Integer id : ids) {
            this.deleteById(id);
        }
    }
}
