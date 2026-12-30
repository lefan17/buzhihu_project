package com.example.service;

import cn.hutool.core.date.DateUtil;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.entity.Account;
import com.example.entity.Comment;
import com.example.exception.CustomException;
import com.example.mapper.CommentMapper;
import com.example.utils.HtmlUtils;
import com.example.utils.TokenUtils;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.List;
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

    /**
     * 新增（根评论回填 root_id 与落库同事务，避免 root_id 为空）
     */
    @Transactional(rollbackFor = Exception.class)
    public void add(Comment comment) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            comment.setUserId(currentUser.getId());
        }
        comment.setContent(HtmlUtils.sanitize(comment.getContent()));  // 消毒，防 XSS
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
    public void updateById(Comment comment) {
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
        for (Comment c : commentList) {  // 查询回复列表
            Comment param = new Comment();
            param.setRootId(c.getId());
            List<Comment> children = this.selectAll(param);
            children = children.stream().filter(child -> !child.getId().equals(c.getId())).collect(Collectors.toList());  // 排除当前查询结果里最外层节点
            c.setChildren(children);
        }
        return commentList;
    }

    /**
     * 分页查询
     */
    public PageInfo<Comment> selectPage(Comment comment, Integer pageNum, Integer pageSize) {
        PageHelper.startPage(pageNum, pageSize);
        List<Comment> list = commentMapper.selectAll(comment);
        return PageInfo.of(list);
    }

    public Integer selectCount(Integer fid, String module) {
        return commentMapper.selectCount(fid, module);
    }


}