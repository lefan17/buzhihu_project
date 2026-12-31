package com.example.service;

import com.example.utils.PageUtils;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.ObjectUtil;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.dto.RegisterDTO;
import com.example.entity.*;
import com.example.exception.CustomException;
import com.example.mapper.ActivityMapper;
import com.example.mapper.ActivitySignMapper;
import com.example.mapper.BlogMapper;
import com.example.mapper.CollectMapper;
import com.example.mapper.CommentMapper;
import com.example.mapper.FollowMapper;
import com.example.mapper.LikesMapper;
import com.example.mapper.NotificationMapper;
import com.example.mapper.ReportMapper;
import com.example.mapper.UserMapper;
import com.example.utils.PasswordUtils;
import com.example.utils.TokenUtils;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class UserService {

    @Resource
    private UserMapper userMapper;

    @Resource
    private BlogMapper blogMapper;

    @Resource
    private FollowMapper followMapper;

    @Resource
    private ActivityMapper activityMapper;

    @Resource
    private ActivitySignMapper activitySignMapper;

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
    private ActivityService activityService;

    public User add(User user) {
        if (user.getUsername() == null || !user.getUsername().matches("^[A-Za-z0-9_]{3,20}$")) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "用户名须为3-20位字母、数字或下划线");
        }
        if (!PasswordUtils.isStrong(user.getPassword())) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "密码须为8-32位且同时包含字母和数字");
        }
        //判断用户账号是否为空
        User dbUser = userMapper.selectByUsername(user.getUsername());
        if (dbUser != null) {
            throw new CustomException(ResultCodeEnum.USER_EXIST_ERROR);
        }
        //密码 BCrypt 加盐哈希存储
        user.setPassword(PasswordUtils.encode(user.getPassword()));
        //姓名默认使用用户名
        if (ObjectUtil.isEmpty(user.getName())) {
            user.setName(user.getUsername());
        }
        //判断角色类型
        user.setRole(RoleEnum.USER.name());
        user.setStatus("0");
        user.setCreateTime(DateUtil.today());
        user.setTokenVersion(0);
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            throw new CustomException(ResultCodeEnum.USER_EXIST_ERROR);
        }
        return user;
    }

    /**
     * 删除用户：应用层级联清理其内容与关系（同事务），避免孤立数据。
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(Integer id) {
        // 1. 删除其创建的博客（并级联清理博客的评论/点赞/收藏/通知/举报）
        for (Blog b : blogMapper.selectUserBlog(id)) {
            commentMapper.deleteByFidAndModule(b.getId(), "博客");
            likesMapper.deleteByFidAndModule(b.getId(), "博客");
            collectMapper.deleteByFidAndModule(b.getId(), "博客");
            notificationMapper.deleteByFidAndModule("博客", b.getId());
            reportMapper.deleteByFidAndModule("博客", b.getId());
            blogMapper.deleteById(b.getId());
        }
        // 2. 删除其创建的活动（activityService.deleteById 内部已做级联）
        for (Activity a : activityMapper.selectByUserId(id)) {
            activityService.deleteById(a.getId());
        }
        // 3. 清理其评论、点赞、收藏、关注
        commentMapper.deleteByUserId(id);
        likesMapper.deleteByUserId(id);
        collectMapper.deleteByUserId(id);
        followMapper.deleteByUserId(id);
        // 3.1 F-02：报名逐条删除并同事务回补对应活动的 sign_count，避免删用户后计数漂移
        for (ActivitySign sign : activitySignMapper.selectByUserId(id)) {
            int rows = activitySignMapper.deleteById(sign.getId());
            if (rows > 0) {
                activityMapper.decrementSignCount(sign.getActivityId());
            }
        }
        // 3.2 通知清理：删除该用户收件箱(user_id) 与该 USER 作为触发人产生的通知(actor_id)。
        // F-09：SYSTEM 通知 actor_id 恒为 null（createSystem），且 deleteByActorId 显式排除 type='SYSTEM'，
        // 故删 USER 不会误删 ADMIN/系统发给其他用户的通知，仅清理该 USER 自身 COMMENT/LIKE 等通知。
        notificationMapper.deleteByUserId(id);
        notificationMapper.deleteByActorId(id);
        // 3.3 F-03：清理该用户提交的举报，避免举报孤儿（已处理历史由内容删除侧 tombstone 保留）
        reportMapper.deleteByUserId(id);
        // 4. 删除用户主记录
        userMapper.deleteById(id);
    }

    /**
     * 封禁/解封用户（仅对存在的普通用户生效）
     */
    public void ban(Integer id) {
        checkUserTarget(id);
        userMapper.updateStatus(id, "1");
    }

    public void unban(Integer id) {
        checkUserTarget(id);
        userMapper.updateStatus(id, "0");
    }

    private void checkUserTarget(Integer id) {
        User target = id == null ? null : userMapper.selectById(id);
        if (target == null || !RoleEnum.USER.name().equals(target.getRole())) {
            throw new CustomException(ResultCodeEnum.USER_NOT_EXIST_ERROR);
        }
    }

    //批量删除
    @Transactional(rollbackFor = Exception.class)
    public void deleteBatch(List<Integer> ids) {
        for (Integer id : ids) {
            this.deleteById(id);
        }
    }

    public void updateById(User user) {
        userMapper.updateById(user);
    }

    /**
     * 资料更新（仅白名单字段）
     */
    public void updateProfile(com.example.dto.UserProfileUpdateDTO dto) {
        if (dto == null || dto.getId() == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR);
        }
        // P1-7：至少提供一个待修改字段，避免空 <set> 生成非法 SQL 导致 500
        boolean hasField = isNotBlank(dto.getName()) || isNotBlank(dto.getAvatar()) || isNotBlank(dto.getPhone())
                || isNotBlank(dto.getEmail()) || isNotBlank(dto.getSex()) || isNotBlank(dto.getInfo())
                || isNotBlank(dto.getBirth());
        if (!hasField) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "至少需要修改一个资料字段");
        }
        if (dto.getName() != null && dto.getName().trim().length() > 50) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "姓名长度不能超过50");
        }
        if (dto.getPhone() != null && dto.getPhone().trim().length() > 20) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "电话长度不能超过20");
        }
        if (dto.getEmail() != null) {
            String email = dto.getEmail().trim();
            if (email.length() > 100) {
                throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "邮箱长度不能超过100");
            }
            if (!email.isEmpty() && !email.matches("^[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+$")) {
                throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "邮箱格式不正确");
            }
        }
        if (dto.getInfo() != null && dto.getInfo().length() > 500) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "简介长度不能超过500");
        }
        if (dto.getBirth() != null) {
            String birth = dto.getBirth().trim();
            if (!birth.isEmpty() && !birth.matches("^\\d{4}-\\d{2}-\\d{2}$")) {
                throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "生日格式须为 yyyy-MM-dd");
            }
        }
        if (dto.getSex() != null) {
            String sex = dto.getSex().trim();
            if (!sex.isEmpty() && !"男".equals(sex) && !"女".equals(sex) && !"保密".equals(sex)) {
                throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "性别取值不合法");
            }
        }
        userMapper.updateProfile(dto);
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    public User selectById(Integer id) {
        return userMapper.selectById(id);
    }

    /**
     * 公开个人主页信息（博客数/粉丝数/关注数/是否已关注）
     */
    public Map<String, Object> publicInfo(Integer id) {
        User user = selectById(id);
        if (ObjectUtil.isNull(user)) {
            throw new CustomException(ResultCodeEnum.USER_NOT_EXIST_ERROR);
        }
        Map<String, Object> map = new HashMap<>();
        // 只返回可公开字段，避免泄露 password/phone/email
        map.put("user", new UserProfileVO(user));
        map.put("blogCount", blogMapper.selectUserBlog(id).size());
        map.put("followers", followMapper.countFollowers(id));
        map.put("following", followMapper.countFollowing(id));
        Account currentUser = TokenUtils.getCurrentUser();
        boolean isFollowing = currentUser.getId() != null
                && followMapper.selectByUserAndFollow(currentUser.getId(), id) != null;
        map.put("isFollowing", isFollowing);
        return map;
    }

    public List<User> selectAll(User user) {
        return userMapper.selectAll(user);
    }

    public PageInfo<User> selectPage(User user, Integer pageNum, Integer pageSize) {
        PageUtils.startPage(pageNum, pageSize);
        List<User> list = userMapper.selectAll(user);
        return PageInfo.of(list);
    }

    public Account login(Account account) {
        Account dbUser = userMapper.selectByUsername(account.getUsername());
        if (ObjectUtil.isNull(dbUser)) {
            // 统一文案，避免账号枚举
            throw new CustomException(ResultCodeEnum.USER_ACCOUNT_ERROR);
        }
        if (!PasswordUtils.matches(account.getPassword(), dbUser.getPassword())) {
            throw new CustomException(ResultCodeEnum.USER_ACCOUNT_ERROR);
        }
        if ("1".equals(dbUser.getStatus())) {
            throw new CustomException(ResultCodeEnum.USER_BANNED);
        }
        // 历史 MD5 密文在登录成功后自动升级为 BCrypt
        if (PasswordUtils.isLegacy(dbUser.getPassword())) {
            dbUser.setPassword(PasswordUtils.encode(account.getPassword()));
            userMapper.updateById((User) dbUser);
        }
        // 生成token（使用独立密钥，不再以密码哈希作为签名密钥）
        String tokenData = dbUser.getId() + "-" + RoleEnum.USER.name();
        String token = TokenUtils.createToken(tokenData, dbUser.getTokenVersion());
        dbUser.setToken(token);
        return dbUser;
    }

    /**
     * 注册
     */
    public User register(RegisterDTO dto) {
        User user = new User();
        user.setUsername(dto.getUsername());
        user.setPassword(dto.getPassword());
        return add(user);
    }

    /**
     * 修改密码（以当前登录用户为准，不信任请求体里的 username）
     */
    public void updatePassword(Account account) {
        Account currentUser = TokenUtils.getCurrentUser();
        User dbUser = currentUser.getId() == null ? null : userMapper.selectById(currentUser.getId());
        if (ObjectUtil.isNull(dbUser)) {
            throw new CustomException(ResultCodeEnum.USER_NOT_EXIST_ERROR);
        }
        if (!PasswordUtils.matches(account.getPassword(), dbUser.getPassword())) {
            throw new CustomException(ResultCodeEnum.PARAM_PASSWORD_ERROR);
        }
        if (!PasswordUtils.isStrong(account.getNewPassword())) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "新密码须为8-32位且同时包含字母和数字");
        }
        String encoded = PasswordUtils.encode(account.getNewPassword());
        userMapper.updatePasswordAndIncrementTokenVersion(dbUser.getId(), encoded);
        dbUser.setPassword(encoded);
        dbUser.setTokenVersion((dbUser.getTokenVersion() == null ? 0 : dbUser.getTokenVersion()) + 1);
    }
}
