package com.example.service;

import com.example.common.enums.LikesModuleEnum;
import com.example.common.enums.ResultCodeEnum;
import com.example.dto.IdCountDTO;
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

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    /**
     * P2-3：批量统计多个目标的收藏数（fid -> 数量；无记录的不在 Map 中）
     */
    public Map<Integer, Integer> countByFidsAndModule(List<Integer> fids, String module) {
        if (fids == null || fids.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Integer, Integer> map = new HashMap<>();
        List<IdCountDTO> rows = collectMapper.countByFidsAndModule(fids, module);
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
     * P2-3：某用户在一批目标中已收藏的 fid 集合
     */
    public Set<Integer> selectFidsByUserAndModule(Integer userId, String module, List<Integer> fids) {
        if (userId == null || fids == null || fids.isEmpty()) {
            return Collections.emptySet();
        }
        List<Integer> list = collectMapper.selectFidsByUserAndModule(userId, module, fids);
        return list == null ? Collections.emptySet() : new HashSet<>(list);
    }

}
