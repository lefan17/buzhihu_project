package com.example.service;

import com.example.utils.PageUtils;

import cn.hutool.core.date.DateUtil;
import com.example.common.enums.ResultCodeEnum;
import com.example.entity.*;
import com.example.exception.CustomException;
import com.example.mapper.*;
import com.example.utils.TokenUtils;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.util.List;

/**
 * 内容举报业务处理
 */
@Service
public class ReportService {

    @Resource
    private ReportMapper reportMapper;
    @Resource
    private BlogMapper blogMapper;
    @Resource
    private ActivityMapper activityMapper;
    @Resource
    private CommentMapper commentMapper;
    @Resource
    private BlogService blogService;
    @Resource
    private ActivityService activityService;
    @Resource
    private CommentService commentService;
    @Resource
    private UserService userService;

    @Resource
    private NotificationService notificationService;

    /**
     * 新增举报：校验模块合法、目标内容真实存在、同一用户对同一目标待处理举报去重
     */
    @Transactional(rollbackFor = Exception.class)
    public void add(Report report) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (currentUser == null || currentUser.getId() == null) {
            throw new CustomException(ResultCodeEnum.USER_NOT_LOGIN);
        }
        String module = report.getModule();
        if (!"博客".equals(module) && !"活动".equals(module) && !"评论".equals(module)) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "举报对象类型不合法");
        }
        if (report.getFid() == null || !contentExists(report)) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "举报的内容不存在");
        }
        if (reportMapper.countPendingByUserAndTarget(currentUser.getId(), module, report.getFid()) > 0) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "你已举报该内容，请勿重复举报");
        }
        report.setUserId(currentUser.getId());
        report.setTime(DateUtil.now());
        report.setStatus(0);
        try {
            reportMapper.insert(report);
        } catch (DuplicateKeyException e) {
            // P2-4：并发下由唯一索引 uk_report_pending 兜底，转成友好业务提示
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "你已举报该内容，请勿重复举报");
        }
    }

    /**
     * 分页查询（后台）
     */
    public PageInfo<Report> selectPage(Report report, Integer pageNum, Integer pageSize) {
        PageUtils.startPage(pageNum, pageSize);
        List<Report> list = reportMapper.selectAll(report);
        return PageInfo.of(list);
    }

    /**
     * 我的举报（当前登录用户）
     */
    public PageInfo<Report> myReports(Integer userId, Integer pageNum, Integer pageSize) {
        PageUtils.startPage(pageNum, pageSize);
        List<Report> list = reportMapper.selectByUserId(userId);
        return PageInfo.of(list);
    }

    /**
     * 处理举报：IGNORE 忽略 / DELETE 删除内容 / BAN 封禁内容作者
     * 已处理的不允许重复处理；处理结果回执举报人（IGNORE 也回执）。
     */
    @Transactional(rollbackFor = Exception.class)
    public void handle(Integer id, String action) {
        if (!"IGNORE".equals(action) && !"DELETE".equals(action) && !"BAN".equals(action)) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "处理动作不合法");
        }
        Report report = reportMapper.selectById(id);
        if (report == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "举报记录不存在");
        }
        if (report.getStatus() != null && report.getStatus() == 1) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "该举报已处理，请勿重复处理");
        }
        Account currentUser = TokenUtils.getCurrentUser();
        // 先记录内容作者，删除内容后就查不到了
        Integer ownerId = findOwnerId(report);
        // F-01：目标内容无普通用户作者（如管理员/系统创建的活动）时，BAN 无法定位 USER，
        // 必须明确拒绝，绝不能退化为封禁同号 user（会错封）。
        if ("BAN".equals(action) && ownerId == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "该内容无可封禁的普通用户作者，BAN 不受支持");
        }
        report.setStatus(1);
        report.setHandleResult(action);
        report.setHandlerId(currentUser.getId());
        report.setHandleTime(DateUtil.now());
        reportMapper.updateById(report);

        if ("DELETE".equals(action)) {
            if ("博客".equals(report.getModule())) {
                blogService.deleteById(report.getFid());
            } else if ("活动".equals(report.getModule())) {
                activityService.deleteById(report.getFid());
            } else if ("评论".equals(report.getModule())) {
                commentService.deleteById(report.getFid());
            }
            // 回执：告知内容作者
            if (ownerId != null) {
                safeNotify(ownerId, report.getModule(), report.getFid(),
                        "你发布的" + moduleName(report.getModule()) + "因违规已被管理员删除");
            }
        } else if ("BAN".equals(action)) {
            if (ownerId != null) {
                userService.ban(ownerId);
                safeNotify(ownerId, report.getModule(), report.getFid(),
                        "你的账号因发布违规内容已被封禁，如有异议请联系管理员");
            }
        }
        // 回执给举报人（含 IGNORE）
        // F-08：移除按裸数值 id 的“跨角色自通知”拦截——ADMIN 与举报人可能同号，
        // 但属于不同角色/表，绝不能因此静默跳过回执。IGNORE/DELETE/BAN 都必须回执举报人。
        Integer reporterId = report.getUserId();
        if (reporterId != null) {
            String resultText = "IGNORE".equals(action) ? "已核实，暂不处理"
                    : ("DELETE".equals(action) ? "已删除违规内容" : "已封禁违规账号");
            safeNotify(reporterId, report.getModule(), report.getFid(),
                    "你的举报已处理：" + resultText);
        }
    }

    /**
     * 通知失败不影响主业务
     */
    private void safeNotify(Integer recipientId, String module, Integer fid, String content) {
        try {
            // 系统通知：明确的系统发送者（actorId=null/type=SYSTEM），不占用 USER actor_id
            notificationService.createSystem(recipientId, module, fid, content);
        } catch (Exception ignored) {
        }
    }

    private String moduleName(String module) {
        if ("博客".equals(module)) {
            return "博客";
        }
        if ("活动".equals(module)) {
            return "活动";
        }
        return "评论";
    }

    /**
     * 校验被举报内容是否真实存在。与 findOwnerId 解耦：管理员/系统创建的活动无 USER owner
     * （user_id 为 null），仍应允许被举报，故存在性只按主表记录判定，不依赖 owner。
     */
    private boolean contentExists(Report report) {
        if ("博客".equals(report.getModule())) {
            return blogMapper.selectById(report.getFid()) != null;
        }
        if ("活动".equals(report.getModule())) {
            return activityMapper.selectById(report.getFid()) != null;
        }
        if ("评论".equals(report.getModule())) {
            return commentMapper.selectById(report.getFid()) != null;
        }
        return false;
    }

    /**
     * 查询被举报内容的作者ID（仅用于处理时的作者定位/通知）
     */
    private Integer findOwnerId(Report report) {
        if ("博客".equals(report.getModule())) {
            Blog blog = blogMapper.selectById(report.getFid());
            return blog == null ? null : blog.getUserId();
        }
        if ("活动".equals(report.getModule())) {
            Activity activity = activityMapper.selectById(report.getFid());
            return activity == null ? null : activity.getUserId();
        }
        if ("评论".equals(report.getModule())) {
            Comment comment = commentMapper.selectById(report.getFid());
            return comment == null ? null : comment.getUserId();
        }
        return null;
    }
}
