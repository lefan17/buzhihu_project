package com.example.service;

import com.example.common.enums.LikesModuleEnum;
import com.example.common.enums.ResultCodeEnum;
import com.example.entity.Account;
import com.example.entity.Collect;
import com.example.exception.CustomException;
import com.example.mapper.ActivityMapper;
import com.example.mapper.BlogMapper;
import com.example.mapper.CollectMapper;
import com.example.utils.TokenUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;

@Service
public class CollectService {

    @Resource
    CollectMapper collectMapper;

    @Resource
    NotificationService notificationService;

    @Resource
    BlogMapper blogMapper;

    @Resource
    ActivityMapper activityMapper;


    @Transactional(rollbackFor = Exception.class)
    public void set(Collect collect) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (currentUser == null || currentUser.getId() == null) {
            throw new CustomException(ResultCodeEnum.USER_NOT_LOGIN);
        }
        // 安全（P1-3）：module 仅允许白名单（博客/活动），fid 必须指向真实存在的对象
        if (collect == null || collect.getFid() == null || collect.getModule() == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR);
        }
        if (LikesModuleEnum.BLOG.getValue().equals(collect.getModule())) {
            if (blogMapper.selectById(collect.getFid()) == null) {
                throw new CustomException(ResultCodeEnum.NOT_FOUND.code, "博客不存在");
            }
        } else if (LikesModuleEnum.ACTIVITY.getValue().equals(collect.getModule())) {
            if (activityMapper.selectById(collect.getFid()) == null) {
                throw new CustomException(ResultCodeEnum.ACTIVITY_NOT_EXIST);
            }
        } else {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "不支持的收藏模块");
        }
        collect.setUserId(currentUser.getId());
        Collect dblCollect = collectMapper.selectUserCollect(collect);
        if (dblCollect == null) {
            try {
                collectMapper.insert(collect);
            } catch (DuplicateKeyException e) {
                // 并发重复收藏，唯一键兜底，幂等返回
                return;
            }
            // 站内通知（失败不影响收藏主流程）
            try {
                notificationService.onCollect(collect);
            } catch (Exception ignored) {
            }
        } else {
            collectMapper.deleteById(dblCollect.getId());
        }
    }

    /**
     * 查询当前用户是否收藏过
     */
    public Collect selectUserCollect(Integer fid, String module) {
        Account currentUser = TokenUtils.getCurrentUser();
        Collect collect = new Collect();
        collect.setUserId(currentUser.getId());
        collect.setFid(fid);
        collect.setModule(module);
        return collectMapper.selectUserCollect(collect);
    }

    public int selectByFidAndModule(Integer fid, String module) {
        return collectMapper.selectByFidAndModule(fid, module);
    }

}
