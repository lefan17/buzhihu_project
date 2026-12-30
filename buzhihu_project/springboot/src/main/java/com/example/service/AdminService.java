package com.example.service;

import com.example.utils.PageUtils;

import cn.hutool.core.util.ObjectUtil;
import com.example.common.Constants;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.entity.Account;
import com.example.entity.Admin;
import com.example.exception.CustomException;
import com.example.mapper.AdminMapper;
import com.example.utils.PasswordUtils;
import com.example.utils.TokenUtils;
import org.springframework.dao.DuplicateKeyException;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.List;

/**
 * 管理员业务处理
 **/
@Service
public class AdminService {

    @Resource
    private AdminMapper adminMapper;

    /**
     * 新增
     */
    public Integer add(Admin admin) {
        if (admin.getUsername() == null || !admin.getUsername().matches("^[A-Za-z0-9_]{3,20}$")) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "用户名须为3-20位字母、数字或下划线");
        }
        if (!PasswordUtils.isStrong(admin.getPassword())) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "管理员密码须为8-32位且同时包含字母和数字");
        }
        Admin dbAdmin = adminMapper.selectByUsername(admin.getUsername());
        if (ObjectUtil.isNotNull(dbAdmin)) {
            throw new CustomException(ResultCodeEnum.USER_EXIST_ERROR);
        }
        //密码 BCrypt 加盐哈希存储
        admin.setPassword(PasswordUtils.encode(admin.getPassword()));
        if (ObjectUtil.isEmpty(admin.getName())) {
            admin.setName(admin.getUsername());
        }
        admin.setRole(RoleEnum.ADMIN.name());
        admin.setTokenVersion(0);
        try {
            adminMapper.insert(admin);
        } catch (DuplicateKeyException e) {
            throw new CustomException(ResultCodeEnum.USER_EXIST_ERROR);
        }
        return admin.getId();
    }

    /**
     * 删除
     */
    public void deleteById(Integer id) {
        adminMapper.deleteById(id);
    }

    /**
     * 批量删除
     */
    public void deleteBatch(List<Integer> ids) {
        for (Integer id : ids) {
            adminMapper.deleteById(id);
        }
    }

    /**
     * 修改
     */
    public void updateById(Admin admin) {
        adminMapper.updateById(admin);
    }

    /**
     * 根据ID查询
     */
    public Admin selectById(Integer id) {
        return adminMapper.selectById(id);
    }

    /**
     * 查询所有
     */
    public List<Admin> selectAll(Admin admin) {
        return adminMapper.selectAll(admin);
    }

    /**
     * 分页查询
     */
    public PageInfo<Admin> selectPage(Admin admin, Integer pageNum, Integer pageSize) {
        PageUtils.startPage(pageNum, pageSize);
        List<Admin> list = adminMapper.selectAll(admin);
        return PageInfo.of(list);
    }

    /**
     * 登录
     */
    public Account login(Account account) {
        Admin dbAdmin = adminMapper.selectByUsername(account.getUsername());
        if (ObjectUtil.isNull(dbAdmin)) {
            // 统一文案，避免账号枚举
            throw new CustomException(ResultCodeEnum.USER_ACCOUNT_ERROR);
        }
        if (!PasswordUtils.matches(account.getPassword(), dbAdmin.getPassword())) {
            throw new CustomException(ResultCodeEnum.USER_ACCOUNT_ERROR);
        }
        // 历史 MD5 密文在登录成功后自动升级为 BCrypt
        if (PasswordUtils.isLegacy(dbAdmin.getPassword())) {
            dbAdmin.setPassword(PasswordUtils.encode(account.getPassword()));
            adminMapper.updateById(dbAdmin);
        }
        // 生成token（使用独立密钥）
        String tokenData = dbAdmin.getId() + "-" + RoleEnum.ADMIN.name();
        String token = TokenUtils.createToken(tokenData, dbAdmin.getTokenVersion());
        dbAdmin.setToken(token);
        return dbAdmin;
    }


    /**
     * 修改密码（以当前登录管理员为准）
     */
    public void updatePassword(Account account) {
        Account currentUser = TokenUtils.getCurrentUser();
        Admin dbAdmin = currentUser.getId() == null ? null : adminMapper.selectById(currentUser.getId());
        if (ObjectUtil.isNull(dbAdmin)) {
            throw new CustomException(ResultCodeEnum.USER_NOT_EXIST_ERROR);
        }
        if (!PasswordUtils.matches(account.getPassword(), dbAdmin.getPassword())) {
            throw new CustomException(ResultCodeEnum.PARAM_PASSWORD_ERROR);
        }
        if (!PasswordUtils.isStrong(account.getNewPassword())) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "新密码须为8-32位且同时包含字母和数字");
        }
        String encoded = PasswordUtils.encode(account.getNewPassword());
        adminMapper.updatePasswordAndIncrementTokenVersion(dbAdmin.getId(), encoded);
        dbAdmin.setPassword(encoded);
        dbAdmin.setTokenVersion((dbAdmin.getTokenVersion() == null ? 0 : dbAdmin.getTokenVersion()) + 1);
    }

}
