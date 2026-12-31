package com.example.service;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.dto.CommentAddDTO;
import com.example.dto.CommentUpdateDTO;
import com.example.entity.Account;
import com.example.entity.Comment;
import com.example.exception.CustomException;
import com.example.mapper.CommentMapper;
import com.example.mapper.ActivityMapper;
import com.example.mapper.BlogMapper;
import com.example.utils.HtmlUtils;
import com.example.utils.PageUtils;
import com.example.utils.TokenUtils;
import com.github.pagehelper.PageInfo;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 业务处理
 **/
@Service
public class CommentService {

    @Resource
    private CommentMapper commentMapper;

    @Resource
    private NotificationService notificationService;
    @Resource
    private BlogMapper blogMapper;
    @Resource
    private ActivityMapper activityMapper;

    /**
     * 新增（根评论回填 root_id 与落库同事务，避免 root_id 为空）
     */
    @Transactional(rollbackFor = Exception.class)
    public Comment add(CommentAddDTO dto) {
        Comment comment = new Comment();
        BeanUtils.copyProperties(dto, comment);
        if ("博客".equals(comment.getModule())) {
            if (blogMapper.selectById(comment.getFid()) == null) {
                throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "评论的博客不存在");
            }
        } else if (activityMapper.selectById(comment.getFid()) == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "评论的活动不存在");
        }
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            comment.setUserId(currentUser.getId());
        }
        if (comment.getPid() != null) {
            Comment parent = commentMapper.selectById(comment.getPid());
            if (parent == null || !comment.getFid().equals(parent.getFid())
                    || !comment.getModule().equals(parent.getModule())) {
                throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "父评论不存在或与评论对象不匹配");
            }
            comment.setRootId(parent.getRootId() == null ? parent.getId() : parent.getRootId());
        }
        comment.setContent(cleanContent(comment.getContent()));
        comment.setTime(DateUtil.now());
        commentMapper.insert(comment);
        if (comment.getRootId() == null) {
            comment.setRootId(comment.getId());
            commentMapper.updateById(comment);
        }
        // 站内通知：评论通知作者，回复通知被回复者。
        // F-07：通知失败（如通知 Mapper 异常）不得回滚评论主流程，统一安全包装。
        try {
            notificationService.onComment(comment);
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(CommentService.class)
                    .warn("comment notification failed, comment id={}: {}", comment.getId(), e.getMessage());
        }
        return comment;
    }

    private String cleanContent(String content) {
        String clean = HtmlUtils.sanitize(content);
        if (StrUtil.isBlank(clean)) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "评论内容消毒后不能为空");
        }
        if (clean.length() > 1000) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "评论内容不能超过1000个字符");
        }
        return clean;
    }

    /**
     * 删除（普通用户只能删自己的评论，根评论删除时连带删除其全部子回复）
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(Integer id) {
        Comment comment = commentMapper.selectById(id);
        if (comment != null) {
            Account currentUser = TokenUtils.getCurrentUser();
            if (RoleEnum.USER.name().equals(currentUser.getRole()) && !currentUser.getId().equals(comment.getUserId())) {
                throw new CustomException(ResultCodeEnum.NO_AUTH);
            }
            if (comment.getRootId() != null && comment.getRootId().equals(id)) {
                // 删除根评论及其全部子回复
                commentMapper.deleteByRootId(id);
            } else {
                commentMapper.deleteById(id);
            }
        }
    }

    /**
     * 批量删除（先全量校验归属再删；任一越权整体回滚）
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteBatch(List<Integer> ids) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            for (Integer id : ids) {
                Comment c = commentMapper.selectById(id);
                if (c != null && !currentUser.getId().equals(c.getUserId())) {
                    throw new CustomException(ResultCodeEnum.NO_AUTH);
                }
            }
        }
        for (Integer id : ids) {
            // 复用单条删除，带归属校验与根评论级联
            this.deleteById(id);
        }
    }

    /**
     * 修改
     */
    public void updateById(CommentUpdateDTO dto) {
        Comment comment = new Comment();
        comment.setId(dto.getId());
        comment.setContent(cleanContent(dto.getContent()));
        commentMapper.updateById(comment);
    }

    /**
     * 根据ID查询
     */
    public Comment selectById(Integer id) {
        return commentMapper.selectById(id);
    }

    /**
     * 查询所有
     */
    public List<Comment> selectAll(Comment comment) {
        return commentMapper.selectAll(comment);
    }



    public List<Comment> selectForUser(Comment comment) {
        List<Comment> commentList = commentMapper.selectForUser(comment);  // 查询一级的评论
        if (commentList == null || commentList.isEmpty()) {
            return commentList == null ? Collections.emptyList() : commentList;
        }
        // P2-3：一次批量取出所有根评论的子回复，再按 rootId 分组挂回，替代逐条查询子回复的 N+1
        List<Integer> rootIds = commentList.stream().map(Comment::getId).filter(Objects::nonNull)
                .distinct().collect(Collectors.toList());
        Map<Integer, List<Comment>> childrenByRoot = new HashMap<>();
        if (!rootIds.isEmpty()) {
            List<Comment> allChildren = commentMapper.selectByRootIds(rootIds);
            if (allChildren != null) {
                for (Comment child : allChildren) {
                    if (child != null && child.getRootId() != null) {
                        childrenByRoot.computeIfAbsent(child.getRootId(), k -> new ArrayList<>()).add(child);
                    }
                }
            }
        }
        for (Comment c : commentList) {
            List<Comment> children = childrenByRoot.getOrDefault(c.getId(), new ArrayList<>());
            // 排除当前查询结果里最外层节点（根评论自身的 root_id = 自身 id）
            children.removeIf(child -> child.getId() != null && child.getId().equals(c.getId()));
            c.setChildren(children);
        }
        return commentList;
    }

    /**
     * 分页查询
     */
    public PageInfo<Comment> selectPage(Comment comment, Integer pageNum, Integer pageSize) {
        PageUtils.startPage(pageNum, pageSize);
        List<Comment> list = commentMapper.selectAll(comment);
        return PageInfo.of(list);
    }

    public Integer selectCount(Integer fid, String module) {
        return commentMapper.selectCount(fid, module);
    }


}
