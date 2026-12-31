package com.example.controller;

import cn.hutool.core.net.NetUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.example.common.Result;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.dto.RegisterDTO;
import com.example.entity.Account;
import com.example.exception.CustomException;
import com.example.service.AdminService;
import com.example.service.LoginAttemptService;
import com.example.service.UserService;
import com.example.utils.TokenUtils;
import com.example.utils.PasswordUtils;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 基础前端接口
 */
@RestController
public class WebController {

    @Resource
    private AdminService adminService;

    @Resource
    private UserService userService;

    @Resource
    private LoginAttemptService loginAttemptService;

    /**
     * F-05：可信代理白名单（逗号分隔，支持精确 IP 或 CIDR 网段，如 172.31.0.0/24）。
     * 仅当直接远端命中该列表时才解析 X-Forwarded-For / X-Real-IP；默认空=永不信任转发头，
     * 直接使用 remoteAddr，防止伪造 XFF 绕过账号+IP 限流。IPv6 仅支持精确匹配。
     */
    @Value("${trusted-proxies:}")
    private String trustedProxies;

    @GetMapping("/")
    public Result hello() {
        return Result.success("访问成功");
    }

    private String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        // F-05：仅当直接远端是显式配置的可信代理时，才按受控策略解析转发头。
        // XFF 从右往左解析：跳过可信代理追加的地址，取第一个非可信地址（客户端可控的最左项不被直接采信）。
        if (isTrustedProxy(remote)) {
            String ip = request.getHeader("X-Forwarded-For");
            if (StrUtil.isNotBlank(ip) && !"unknown".equalsIgnoreCase(ip)) {
                String[] hops = ip.split(",");
                for (int i = hops.length - 1; i >= 0; i--) {
                    String hop = hops[i].trim();
                    if (hop.isEmpty() || "unknown".equalsIgnoreCase(hop)) {
                        continue;
                    }
                    if (!isTrustedProxy(hop)) {
                        return hop;
                    }
                }
            }
            String realIp = request.getHeader("X-Real-IP");
            if (StrUtil.isNotBlank(realIp) && !"unknown".equalsIgnoreCase(realIp)) {
                return realIp.trim();
            }
        }
        return remote;
    }

    private boolean isTrustedProxy(String ip) {
        return isTrustedProxy(ip, trustedProxies);
    }

    /**
     * 判断 ip 是否为可信代理：规则以逗号分隔，支持精确 IP 与 IPv4 CIDR 网段；
     * 非法或无法解析的条目一律忽略（不影响其他条目），空配置永不信任。
     */
    static boolean isTrustedProxy(String ip, String trustedProxies) {
        if (ip == null || StrUtil.isBlank(trustedProxies)) {
            return false;
        }
        for (String item : trustedProxies.split(",")) {
            String rule = item.trim();
            if (rule.isEmpty()) {
                continue;
            }
            if (rule.equals(ip)) {
                return true;
            }
            if (rule.contains("/")) {
                try {
                    if (NetUtil.isInRange(ip, rule)) {
                        return true;
                    }
                } catch (Exception ignored) {
                    // 非法 CIDR 条目或地址族不匹配（如 IPv6 对比 IPv4 CIDR）：忽略该条目
                }
            }
        }
        return false;
    }

    /**
     * 登录（带失败限流，防暴力破解与账号枚举）
     */
    @PostMapping("/login")
    public Result login(@RequestBody Account account, HttpServletRequest request) {
        if (ObjectUtil.isEmpty(account.getUsername()) || ObjectUtil.isEmpty(account.getPassword())
                || ObjectUtil.isEmpty(account.getRole())) {
            return Result.error(ResultCodeEnum.PARAM_LOST_ERROR);
        }
        if (!RoleEnum.ADMIN.name().equals(account.getRole()) && !RoleEnum.USER.name().equals(account.getRole())) {
            return Result.error(ResultCodeEnum.PARAM_ERROR);
        }
        String ip = clientIp(request);
        if (loginAttemptService.isBlocked(account.getUsername(), ip)) {
            long sec = loginAttemptService.remainingLockSeconds(account.getUsername(), ip);
            return Result.error("429", "登录失败次数过多，请 " + sec + " 秒后再试");
        }
        try {
            if (RoleEnum.ADMIN.name().equals(account.getRole())) {
                account = adminService.login(account);
            } else {
                account = userService.login(account);
            }
        } catch (CustomException e) {
            loginAttemptService.onFailure(account.getUsername(), ip);
            throw e;
        }
        loginAttemptService.onSuccess(account.getUsername(), ip);
        return Result.success(account);
    }

    /**
     * 注册
     */
    @PostMapping("/register")
    public Result register(@Valid @RequestBody RegisterDTO dto) {
        return Result.success(userService.register(dto).getId());
    }

    /**
     * 修改密码：角色只信任当前认证上下文，忽略请求体里的 role / username
     */
    @PutMapping("/updatePassword")
    public Result updatePassword(@RequestBody Account account) {
        Account currentUser = TokenUtils.getCurrentUser();
        if (currentUser.getId() == null) {
            return Result.error(ResultCodeEnum.USER_NOT_LOGIN);
        }
        if (StrUtil.isBlank(account.getPassword()) || StrUtil.isBlank(account.getNewPassword())) {
            return Result.error(ResultCodeEnum.PARAM_LOST_ERROR);
        }
        if (!PasswordUtils.isStrong(account.getNewPassword())) {
            return Result.error(ResultCodeEnum.PARAM_ERROR.code, "新密码须为8-32位且同时包含字母和数字");
        }
        // 只按认证上下文中的角色分派，忽略请求体 role/username
        if (RoleEnum.ADMIN.name().equals(currentUser.getRole())) {
            adminService.updatePassword(account);
        } else if (RoleEnum.USER.name().equals(currentUser.getRole())) {
            userService.updatePassword(account);
        } else {
            return Result.error(ResultCodeEnum.NO_AUTH);
        }
        return Result.success();
    }

}
