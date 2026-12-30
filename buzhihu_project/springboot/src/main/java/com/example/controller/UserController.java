package com.example.controller;

import com.example.common.Result;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.dto.UserProfileUpdateDTO;
import com.example.entity.Account;
import com.example.entity.User;
import com.example.service.UserService;
import com.example.utils.TokenUtils;
import com.github.pagehelper.PageInfo;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import java.util.List;

@RestController
@RequestMapping("/user")
public class UserController {

    @Resource
    private UserService userService;

    @PostMapping("/add")
    public Result add(@RequestBody User user) {
        return Result.success(userService.add(user).getId());
    }

    //删除
    @DeleteMapping("/delete/{id}")
    public Result deleteById(@PathVariable Integer id) {
        userService.deleteById(id);
        return Result.success();
    }

    //多项删除
    @DeleteMapping("/delete/batch")
    public Result deleteBatch(@RequestBody List<Integer> ids) {
        userService.deleteBatch(ids);
        return Result.success();
    }

    /**
     * 修改资料（仅白名单字段：姓名/头像/电话/邮箱/性别/简介/生日）
     * - USER：强制 id = 当前登录账号 id，无法修改他人，也无法改 role/status/password
     * - ADMIN：可修改指定用户 id 的资料（同样只允许白名单字段）
     */
    @PutMapping("/update")
    public Result updateById(@RequestBody UserProfileUpdateDTO dto) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (currentUser.getId() == null) {
            return Result.error(ResultCodeEnum.USER_NOT_LOGIN);
        }
        if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            // 普通用户仅能改自己：id 不从请求体信任
            dto.setId(currentUser.getId());
        }
        userService.updateProfile(dto);
        return Result.success();
    }

    /**
     * 封禁用户（仅管理员）
     */
    @PutMapping("/ban/{id}")
    public Result ban(@PathVariable Integer id) {
        userService.ban(id);
        return Result.success();
    }

    /**
     * 解禁用户（仅管理员）
     */
    @PutMapping("/unban/{id}")
    public Result unban(@PathVariable Integer id) {
        userService.unban(id);
        return Result.success();
    }

    /**
     * 根据ID查询
     */
    @GetMapping("/selectById/{id}")
    public Result selectById(@PathVariable Integer id) {
        Account current = TokenUtils.getCurrentUser();
        if (current.getId() == null) {
            throw new com.example.exception.CustomException(ResultCodeEnum.USER_NOT_LOGIN);
        }
        if (!RoleEnum.ADMIN.name().equals(current.getRole()) && !id.equals(current.getId())) {
            throw new com.example.exception.CustomException(ResultCodeEnum.NO_AUTH);
        }
        User user = userService.selectById(id);
        if (user == null) {
            throw new com.example.exception.CustomException(ResultCodeEnum.NOT_FOUND.code, "用户不存在");
        }
        return Result.success(user);
    }

    /**
     * 查询所有
     */
    @GetMapping("/selectAll")
    public Result selectAll(User user) {
        List<User> list = userService.selectAll(user);
        return Result.success(list);
    }

    /**
     * 公开个人主页信息
     */
    @GetMapping("/publicInfo/{id}")
    public Result publicInfo(@PathVariable Integer id) {
        return Result.success(userService.publicInfo(id));
    }

    /**
     * 分页查询
     */
    @GetMapping("/selectPage")
    public Result selectPage(User user,
                             @RequestParam(defaultValue = "1") Integer pageNum,
                             @RequestParam(defaultValue = "10") Integer pageSize
                             ) {
        PageInfo<User> page = userService.selectPage(user, pageNum, pageSize);
        return Result.success(page);
    }
}
