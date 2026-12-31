package com.example.service;

import cn.hutool.core.date.DateUtil;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.entity.Account;
import com.example.entity.Follow;
import com.example.entity.User;
import com.example.exception.CustomException;
import com.example.mapper.FollowMapper;
import com.example.mapper.UserMapper;
import com.example.utils.TokenUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.util.HashMap;
import java.util.Map;

/**
 * 用户关注业务处理
 */
@Service
public class FollowService {

    @Resource
    private FollowMapper followMapper;

    @Resource
    private UserMapper userMapper;

    /**
     * 关注/取消关注（切换）
     * 安全（P1-3）：校验目标用户存在且为普通用户、不能关注自己，避免脏关注数据入库。
     */
    @Transactional(rollbackFor = Exception.class)
    public void set(Follow follow) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (currentUser == null || currentUser.getId() == null) {
            throw new CustomException(ResultCodeEnum.USER_NOT_LOGIN);
        }
        if (follow == null || follow.getFollowId() == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR);
        }
        if (follow.getFollowId().equals(currentUser.getId())) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "不能关注自己");
        }
        User target = userMapper.selectById(follow.getFollowId());
        if (target == null || !RoleEnum.USER.name().equals(target.getRole())) {
            throw new CustomException(ResultCodeEnum.USER_NOT_EXIST_ERROR);
        }
        follow.setUserId(currentUser.getId());
        Follow dbFollow = followMapper.selectByUserAndFollow(follow.getUserId(), follow.getFollowId());
        if (dbFollow == null) {
            follow.setTime(DateUtil.now());
            try {
                followMapper.insert(follow);
            } catch (DuplicateKeyException e) {
                // 并发重复关注，唯一键兜底，幂等返回
            }
        } else {
            followMapper.deleteByUserAndFollow(follow.getUserId(), follow.getFollowId());
        }
    }

    /**
     * 当前用户是否已关注某人
     */
    public boolean isFollowing(Integer followId) {
        Account currentUser = TokenUtils.getCurrentUser();
        return followMapper.selectByUserAndFollow(currentUser.getId(), followId) != null;
    }

    /**
     * 粉丝数/关注数
     */
    public Map<String, Integer> count(Integer userId) {
        Map<String, Integer> map = new HashMap<>();
        map.put("followers", followMapper.countFollowers(userId));
        map.put("following", followMapper.countFollowing(userId));
        return map;
    }
}
