package com.example.service;

import com.example.common.enums.LikesModuleEnum;
import com.example.common.enums.ResultCodeEnum;
import com.example.entity.Account;
import com.example.entity.Likes;
import com.example.exception.CustomException;
import com.example.mapper.ActivityMapper;
import com.example.mapper.BlogMapper;
import com.example.mapper.LikesMapper;
import com.example.utils.TokenUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;

@Service
public class LikesService {

    @Resource
    LikesMapper likesMapper;

    @Resource
    NotificationService notificationService;

    @Resource
    BlogMapper blogMapper;

    @Resource
    ActivityMapper activityMapper;

    @Transactional(rollbackFor = Exception.class)
    public void set(Likes likes) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (currentUser == null || currentUser.getId() == null) {
            throw new CustomException(ResultCodeEnum.USER_NOT_LOGIN);
        }
        // 安全（P1-3）：module 仅允许白名单（博客/活动），fid 必须指向真实存在的对象
        if (likes == null || likes.getFid() == null || likes.getModule() == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR);
        }
        if (LikesModuleEnum.BLOG.getValue().equals(likes.getModule())) {
            if (blogMapper.selectById(likes.getFid()) == null) {
                throw new CustomException(ResultCodeEnum.NOT_FOUND.code, "博客不存在");
            }
        } else if (LikesModuleEnum.ACTIVITY.getValue().equals(likes.getModule())) {
            if (activityMapper.selectById(likes.getFid()) == null) {
                throw new CustomException(ResultCodeEnum.ACTIVITY_NOT_EXIST);
            }
        } else {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "不支持的点赞模块");
        }
        likes.setUserId(currentUser.getId());
        Likes dblLikes = likesMapper.selectUserLikes(likes);
        if (dblLikes == null) {
            try {
                likesMapper.insert(likes);
            } catch (DuplicateKeyException e) {
                // 并发重复点赞，唯一键兜底，幂等返回
                return;
            }
            // 站内通知（失败不影响点赞主流程）
            try {
                notificationService.onLike(likes);
            } catch (Exception ignored) {
            }
        } else {
            likesMapper.deleteById(dblLikes.getId());
        }
    }

    /**
     * 查询当前用户是否点过赞
     */
    public Likes selectUserLikes(Integer fid, String module) {
        Account currentUser = TokenUtils.getCurrentUser();
        Likes likes = new Likes();
        likes.setUserId(currentUser.getId());
        likes.setFid(fid);
        likes.setModule(module);
        return likesMapper.selectUserLikes(likes);
    }

    public int selectByFidAndModule(Integer fid, String module) {
        return likesMapper.selectByFidAndModule(fid, module);
    }

}
