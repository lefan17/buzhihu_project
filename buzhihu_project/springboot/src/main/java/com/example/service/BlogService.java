package com.example.service;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONUtil;
import com.example.common.enums.LikesModuleEnum;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.dto.BlogAddDTO;
import com.example.dto.BlogUpdateDTO;
import com.example.entity.*;
import com.example.exception.CustomException;
import com.example.mapper.ActivityMapper;
import com.example.mapper.BlogMapper;
import com.example.mapper.CategoryMapper;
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


import java.util.*;
import java.util.stream.Collectors;

/**
 * 博客信息业务处理
 **/
@Service
public class BlogService {

    @Resource
    private ActivityMapper activityMapper;
    @Resource
    private BlogMapper blogMapper;
    @Resource
    private CategoryMapper categoryMapper;

    @Resource
    UserService userService;

    @Resource
    CollectService collectService;

    @Resource
    LikesService likesService;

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
     * 新增
     */
    public Integer add(BlogAddDTO dto) {
        Blog blog = new Blog();
        BeanUtils.copyProperties(dto, blog);
        validateAndClean(blog);
        blog.setDate(DateUtil.today());
        Account currentUser = TokenUtils.getCurrentUser();
        if (currentUser != null && RoleEnum.USER.name().equals(currentUser.getRole())) {
            // 普通用户只能以自己名义发布，忽略请求中的 userId
            blog.setUserId(currentUser.getId());
        } else {
            // 管理员代发：必须显式选择一个用户作为作者，避免 userId 为空导致作者/通知断链
            blog.setUserId(requireValidAuthor(dto.getUserId()));
        }
        blog.setReadCount(0);
        blogMapper.insert(blog);
        return blog.getId();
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
     * 删除（带归属校验 + 应用层级联清理评论/点赞/收藏/通知/举报）
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(Integer id) {
        Blog blog = blogMapper.selectById(id);
        if (blog != null) {
            Account currentUser = TokenUtils.getCurrentUser();
            if (RoleEnum.USER.name().equals(currentUser.getRole()) && !currentUser.getId().equals(blog.getUserId())) {
                throw new CustomException(ResultCodeEnum.NO_AUTH);
            }
        }
        commentMapper.deleteByFidAndModule(id, "博客");
        likesMapper.deleteByFidAndModule(id, "博客");
        collectMapper.deleteByFidAndModule(id, "博客");
        notificationMapper.deleteByFidAndModule("博客", id);
        reportMapper.deleteByFidAndModule("博客", id);
        blogMapper.deleteById(id);
    }

    /**
     * 批量删除（先全量校验归属再删；任一越权整体回滚）
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteBatch(List<Integer> ids) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            for (Integer id : ids) {
                Blog blog = blogMapper.selectById(id);
                if (blog != null && !currentUser.getId().equals(blog.getUserId())) {
                    throw new CustomException(ResultCodeEnum.NO_AUTH);
                }
            }
        }
        for (Integer id : ids) {
            this.deleteById(id);
        }
    }

    /**
     * 修改
     */
    public Integer updateById(BlogUpdateDTO dto) {
        Blog dbBlog = blogMapper.selectById(dto.getId());
        if (dbBlog == null) {
            throw new CustomException(ResultCodeEnum.NOT_FOUND.code, "博客不存在");
        }
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole()) && !currentUser.getId().equals(dbBlog.getUserId())) {
            throw new CustomException(ResultCodeEnum.NO_AUTH);
        }
        Blog blog = new Blog();
        BeanUtils.copyProperties(dto, blog);
        if (currentUser != null && RoleEnum.USER.name().equals(currentUser.getRole())) {
            // 普通用户编辑不能转移归属
            blog.setUserId(null);
        } else if (dto.getUserId() != null) {
            // 管理员可在编辑时把归属改到另一个有效用户；不传 userId 则保持原归属
            blog.setUserId(requireValidAuthor(dto.getUserId()));
        } else {
            blog.setUserId(null);
        }
        validateAndClean(blog);
        blogMapper.updateById(blog);
        return blog.getId();
    }

    private void validateAndClean(Blog blog) {
        if (categoryMapper.selectById(blog.getCategoryId()) == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "博客分类不存在");
        }
        if (StrUtil.isNotBlank(blog.getTags())) {
            try {
                JSONArray tags = JSONUtil.parseArray(blog.getTags());
                if (tags == null) {
                    throw new IllegalArgumentException("null tags");
                }
            } catch (Exception e) {
                throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "tags 必须是合法 JSON 数组");
            }
        }
        String clean = HtmlUtils.sanitize(blog.getContent());
        if (StrUtil.isBlank(clean)) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "博客内容消毒后不能为空");
        }
        blog.setContent(clean);
        blog.setTitle(blog.getTitle().trim());
    }

    /**
     * 根据ID查询
     */
    /**
     * 根据ID查询
     */
    public Blog selectById(Integer id) {
        Blog blog = blogMapper.selectById(id);
        if (blog == null) {
            throw new CustomException(ResultCodeEnum.NOT_FOUND.code, "博客不存在");
        }
        // 作者信息可能不存在（如管理员创建的博客），需要判空。
        // 安全（P1-1）：公开详情接口只返回可公开的作者字段，绝不把完整 User（手机/邮箱/createTime 等）带出去。
        User user = blog.getUserId() == null ? null : userService.selectById(blog.getUserId());
        Map<Integer, Integer> authorLikes = null;
        Map<Integer, Integer> authorCollects = null;
        boolean currentInAuthor = false;
        if (user != null) {
            List<Blog> userBlogList = blogMapper.selectUserBlog(user.getId());
            // P2-3：作者全部博客的点赞/收藏总数用 GROUP BY 批量统计，替代逐篇 2 次 COUNT 的 N+1
            List<Integer> userBlogIds = userBlogList.stream().map(Blog::getId).filter(Objects::nonNull)
                    .distinct().collect(Collectors.toList());
            authorLikes = likesService.countByFidsAndModule(userBlogIds, LikesModuleEnum.BLOG.getValue());
            authorCollects = collectService.countByFidsAndModule(userBlogIds, LikesModuleEnum.BLOG.getValue());
            currentInAuthor = userBlogIds.contains(id);
            int userLikesCount = authorLikes.values().stream().mapToInt(Integer::intValue).sum();
            int userCollectCount = authorCollects.values().stream().mapToInt(Integer::intValue).sum();
            User publicAuthor = new User();
            publicAuthor.setId(user.getId());
            publicAuthor.setUsername(user.getUsername());
            publicAuthor.setName(user.getName());
            publicAuthor.setAvatar(user.getAvatar());
            publicAuthor.setInfo(user.getInfo());
            publicAuthor.setSex(user.getSex());
            publicAuthor.setBirth(user.getBirth());
            publicAuthor.setBlogCount(userBlogList.size());
            publicAuthor.setLikesCount(userLikesCount);
            publicAuthor.setCollectCount(userCollectCount);
            blog.setUser(publicAuthor);  // 仅公开字段的作者信息
        }
        // 查询当前博客的点赞数据
        int likesCount = currentInAuthor ? authorLikes.getOrDefault(id, 0)
                : likesService.selectByFidAndModule(id, LikesModuleEnum.BLOG.getValue());
        blog.setLikesCount(likesCount);
        Likes userLikes = likesService.selectUserLikes(id, LikesModuleEnum.BLOG.getValue());
        blog.setUserLike(userLikes != null);

        // 查询当前博客的收藏数据
        int collectCount = currentInAuthor ? authorCollects.getOrDefault(id, 0)
                : collectService.selectByFidAndModule(id, LikesModuleEnum.BLOG.getValue());
        blog.setCollectCount(collectCount);
        Collect userCollect = collectService.selectUserCollect(id, LikesModuleEnum.BLOG.getValue());
        blog.setUserCollect(userCollect != null);

        return blog;
    }

    /**
     * 查询所有
     */
    public List<Blog> selectAll(Blog blog) {
        return blogMapper.selectAll(blog);
    }

    /**
     * 分页查询
     */
    public PageInfo<Blog> selectPage(Blog blog, Integer pageNum, Integer pageSize) {
        PageUtils.startPage(pageNum, pageSize);
        List<Blog> list = blogMapper.selectAll(blog);
        fillLikesCount(list);
        return PageInfo.of(list);
    }

    /**
     * 博客榜单
     */


    public List<Blog> selectTop() {
        // P2-3：榜单在 SQL 内按浏览量排序并 LIMIT，避免全量加载后在 Java 排序
        List<Blog> blogList = blogMapper.selectTop(20);
        fillLikesCount(blogList);
        return blogList;
    }

    /**
     * 浏览量+1
     */
    public void updateReadCount(Integer id) {
        blogMapper.updateReadCount(id);
    }

    //  Service
    public Set<Blog> selectRecommend(Integer blogId) {
        Blog blog = this.selectById(blogId);
        Set<Blog> blogSet = new LinkedHashSet<>();
        JSONArray tagsArr;
        try {
            tagsArr = ObjectUtil.isNotEmpty(blog.getTags()) ? JSONUtil.parseArray(blog.getTags()) : null;
        } catch (Exception e) {
            tagsArr = null; // P2-2：tags 非法 JSON 时按无标签处理，不抛 500
        }
        if (tagsArr == null || tagsArr.isEmpty()) {
            return blogSet;
        }
        List<String> tags = new ArrayList<>();
        for (Object tag : tagsArr) {
            if (tag != null && StrUtil.isNotBlank(tag.toString())) {
                tags.add(tag.toString());
            }
        }
        if (tags.isEmpty()) {
            return blogSet;
        }
        // P2-2：SQL 内按标签粗筛、按浏览量排序并 LIMIT，再在 Java 里做精确的 JSON 数组匹配
        List<Blog> candidates = blogMapper.selectRecommend(blogId, tags);
        if (candidates == null) {
            return blogSet;
        }
        for (Blog candidate : candidates) {
            if (candidate == null || candidate.getId() == null || blogId.equals(candidate.getId())) {
                continue;
            }
            if (sharesTag(candidate.getTags(), tags) && blogSet.add(candidate) && blogSet.size() >= 5) {
                break;
            }
        }
        fillLikesCount(new ArrayList<>(blogSet));
        return blogSet;
    }

    /**
     * 判断候选博客的 tags(JSON 数组) 与给定标签集合是否有精确交集。
     * 空/非法 JSON 均按“无匹配”处理，不抛异常。
     */
    private boolean sharesTag(String candidateTags, List<String> tags) {
        if (StrUtil.isBlank(candidateTags)) {
            return false;
        }
        try {
            JSONArray arr = JSONUtil.parseArray(candidateTags);
            for (Object t : arr) {
                if (t != null && tags.contains(t.toString())) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /**
     * P2-3：批量填充博客点赞数（一条 GROUP BY 查询，替代逐篇 COUNT）。
     */
    private void fillLikesCount(List<Blog> blogs) {
        if (blogs == null || blogs.isEmpty()) {
            return;
        }
        List<Integer> ids = blogs.stream().map(Blog::getId).filter(Objects::nonNull)
                .distinct().collect(Collectors.toList());
        if (ids.isEmpty()) {
            return;
        }
        Map<Integer, Integer> likesMap = likesService.countByFidsAndModule(ids, LikesModuleEnum.BLOG.getValue());
        for (Blog b : blogs) {
            b.setLikesCount(b.getId() == null ? 0 : likesMap.getOrDefault(b.getId(), 0));
        }
    }

    public PageInfo<Blog> selectUser(Blog blog, Integer pageNum, Integer pageSize) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            blog.setUserId(currentUser.getId());
        }
        return this.selectPage(blog, pageNum, pageSize);
    }

    // 查询出用户报名的活动列表
    // 查询用户点赞的数据
    public PageInfo<Blog> selectLike(Blog blog, Integer pageNum, Integer pageSize) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            blog.setUserId(currentUser.getId());
        }
        PageUtils.startPage(pageNum, pageSize);
        List<Blog> list = blogMapper.selectLike(blog);
        PageInfo<Blog> pageInfo = PageInfo.of(list);
        fillLikesCount(pageInfo.getList());
        return pageInfo;
    }

    public PageInfo<Blog> selectCollect(Blog blog, Integer pageNum, Integer pageSize) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            blog.setUserId(currentUser.getId());
        }
        PageUtils.startPage(pageNum, pageSize);
        List<Blog> list = blogMapper.selectCollect(blog);
        PageInfo<Blog> pageInfo = PageInfo.of(list);
        fillLikesCount(pageInfo.getList());
        return pageInfo;
    }

    public PageInfo<Blog> selectComment(Blog blog, Integer pageNum, Integer pageSize) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            blog.setUserId(currentUser.getId());
        }
        PageUtils.startPage(pageNum, pageSize);
        List<Blog> list = blogMapper.selectComment(blog);
        PageInfo<Blog> pageInfo = PageInfo.of(list);
        fillLikesCount(pageInfo.getList());
        return pageInfo;
    }

    /**
     * 关注的人发布的博客（关注流）
     */
    public PageInfo<Blog> selectFollow(Blog blog, Integer pageNum, Integer pageSize) {
        Account currentUser = TokenUtils.getCurrentUser();
        blog.setUserId(currentUser.getId());
        PageUtils.startPage(pageNum, pageSize);
        List<Blog> list = blogMapper.selectFollow(blog);
        PageInfo<Blog> pageInfo = PageInfo.of(list);
        fillLikesCount(pageInfo.getList());
        return pageInfo;
    }

}




















