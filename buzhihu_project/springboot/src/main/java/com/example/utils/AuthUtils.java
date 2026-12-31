package com.example.utils;

import cn.hutool.core.util.ObjectUtil;
import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.example.common.Constants;
import com.example.common.config.JwtProperties;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.entity.Account;
import com.example.exception.CustomException;
import com.example.service.AdminService;
import com.example.service.UserService;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 认证工具：用于未被 JwtInterceptor 覆盖的路径（如 /files/**）自行校验 token。
 * 注意：TokenUtils.getCurrentUser 只 decode 不验签，不能单独用于鉴权。
 */
@Component
public class AuthUtils {

    @Resource
    private JwtProperties jwtProperties;

    @Resource
    private AdminService adminService;

    @Resource
    private UserService userService;

    /**
     * 校验当前请求的 token（验签 + 查库），返回登录账号；未登录/伪造/封禁均抛异常。
     */
    public Account current() {
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            throw new CustomException(ResultCodeEnum.TOKEN_INVALID_ERROR);
        }
        HttpServletRequest request = attributes.getRequest();
        String token = request.getHeader(Constants.TOKEN);
        if (ObjectUtil.isEmpty(token)) {
            throw new CustomException(ResultCodeEnum.TOKEN_INVALID_ERROR);
        }
        // 1. 验签（必须，不能只 decode）
        DecodedJWT jwt;
        try {
            JWTVerifier verifier = JWT.require(Algorithm.HMAC256(jwtProperties.getSecret())).build();
            jwt = verifier.verify(token);
        } catch (JWTVerificationException e) {
            throw new CustomException(ResultCodeEnum.TOKEN_CHECK_ERROR);
        }
        // 2. 解析身份并查库
        Account account;
        String role;
        try {
            String userRole = jwt.getAudience().get(0);
            String userId = userRole.split("-")[0];
            role = userRole.split("-")[1];
            if (RoleEnum.ADMIN.name().equals(role)) {
                account = adminService.selectById(Integer.valueOf(userId));
            } else if (RoleEnum.USER.name().equals(role)) {
                account = userService.selectById(Integer.valueOf(userId));
            } else {
                // 非法角色一律按认证失败处理
                throw new CustomException(ResultCodeEnum.TOKEN_CHECK_ERROR);
            }
        } catch (Exception e) {
            throw new CustomException(ResultCodeEnum.TOKEN_CHECK_ERROR);
        }
        if (ObjectUtil.isNull(account)) {
            throw new CustomException(ResultCodeEnum.USER_NOT_EXIST_ERROR);
        }
        if ("1".equals(account.getStatus())) {
            throw new CustomException(ResultCodeEnum.USER_BANNED);
        }
        Integer claimVersion = jwt.getClaim("tv").asInt();
        int currentVersion = account.getTokenVersion() == null ? 0 : account.getTokenVersion();
        if (claimVersion == null || claimVersion != currentVersion) {
            throw new CustomException(ResultCodeEnum.TOKEN_CHECK_ERROR);
        }
        return account;
    }
}
