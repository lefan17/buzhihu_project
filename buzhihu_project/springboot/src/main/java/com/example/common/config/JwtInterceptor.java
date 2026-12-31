package com.example.common.config;

import cn.hutool.core.util.ObjectUtil;
import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.example.common.Constants;
import com.example.common.enums.ResultCodeEnum;
import com.example.common.enums.RoleEnum;
import com.example.entity.Account;
import com.example.exception.CustomException;
import com.example.service.AdminService;
import com.example.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * jwt拦截器
 * 安全顺序：先验签（失败统一认证失败，不触达任何用户查询，防账号枚举），
 * 验签通过后再解析身份、校验角色白名单、查库与封禁状态、管理员权限。
 */
@Component
public class JwtInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(JwtInterceptor.class);

    @Resource
    private AdminService adminService;

    @Resource
    private UserService userService;

    @Resource
    private JwtProperties jwtProperties;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 1. token 只从 Header 获取，禁止查询串回退。
        String token = request.getHeader(Constants.TOKEN);
        if (ObjectUtil.isEmpty(token)) {
            throw new CustomException(ResultCodeEnum.TOKEN_INVALID_ERROR);
        }
        // 2. 先验签（必须）：伪造/错误密钥的 token 在此即失败，且不触发任何用户查询
        DecodedJWT jwt;
        try {
            JWTVerifier jwtVerifier = JWT.require(Algorithm.HMAC256(jwtProperties.getSecret())).build();
            jwt = jwtVerifier.verify(token);
        } catch (JWTVerificationException e) {
            throw new CustomException(ResultCodeEnum.TOKEN_CHECK_ERROR);
        }
        // 3. 验签通过后再解析身份
        Integer userId;
        String role;
        try {
            String userRole = jwt.getAudience().get(0);
            userId = Integer.valueOf(userRole.split("-")[0]);
            role = userRole.split("-")[1];
        } catch (Exception e) {
            throw new CustomException(ResultCodeEnum.TOKEN_CHECK_ERROR);
        }
        // 角色白名单：非法角色一律按认证失败处理
        if (!RoleEnum.ADMIN.name().equals(role) && !RoleEnum.USER.name().equals(role)) {
            throw new CustomException(ResultCodeEnum.TOKEN_CHECK_ERROR);
        }
        // 4. 根据 userId 查询数据库
        Account account = RoleEnum.ADMIN.name().equals(role)
                ? adminService.selectById(userId)
                : userService.selectById(userId);
        if (ObjectUtil.isNull(account)) {
            throw new CustomException(ResultCodeEnum.USER_NOT_EXIST_ERROR);
        }
        if ("1".equals(account.getStatus())) {
            throw new CustomException(ResultCodeEnum.USER_BANNED);
        }
        // 5. 改密后 token_version 递增，旧令牌立即失效；历史无 tv claim 的令牌同样拒绝。
        Integer claimVersion = jwt.getClaim("tv").asInt();
        int currentVersion = account.getTokenVersion() == null ? 0 : account.getTokenVersion();
        if (claimVersion == null || claimVersion != currentVersion) {
            throw new CustomException(ResultCodeEnum.TOKEN_CHECK_ERROR);
        }
        // 6. 后台管理接口仅允许管理员访问。
        // 安全：权限判断必须使用“去掉路径参数（;...）、解码后的规范化路径”。
        // 原始 requestURI 可能带 ;x 矩阵参数，而 Spring 路由匹配前会剥离它，
        // 若直接用原始 URI 做前缀判断，/admin;x/selectPage 将绕过管理员校验（P0-1）。
        String path = normalizedPath(request);
        if (path == null) {
            throw new CustomException(ResultCodeEnum.NO_AUTH);
        }
        if (requireAdmin(path) && !RoleEnum.ADMIN.name().equals(role)) {
            throw new CustomException(ResultCodeEnum.NO_AUTH);
        }
        return true;
    }

    /**
     * 规范化请求路径：去掉 contextPath 并做一次 URL 解码。
     * 含分号矩阵参数/反斜杠/编码后的分号或反斜杠一律视为可疑请求（返回 null，由调用方拒绝）。
     * 注意：这是路由鉴权的第一道防线；另有 SuspiciousPathFilter 在进入 Spring MVC 前兜底拒绝。
     */
    static String normalizedPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return null;
        }
        String ctx = request.getContextPath();
        if (!ObjectUtil.isEmpty(ctx) && uri.startsWith(ctx)) {
            uri = uri.substring(ctx.length());
        }
        if (uri.isEmpty()) {
            uri = "/";
        }
        String decoded;
        try {
            decoded = UriUtils.decode(uri, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
        String rawLower = uri.toLowerCase(Locale.ROOT);
        String decLower = decoded.toLowerCase(Locale.ROOT);
        if (decoded.indexOf(';') >= 0 || rawLower.contains("%3b") || decLower.contains("%3b")
                || decoded.indexOf('\\') >= 0 || rawLower.contains("%5c") || decLower.contains("%5c")) {
            return null;
        }
        // 合并重复斜杠，防止 //admin/... 之类与路由归一化不一致
        return decoded.replaceAll("/{2,}", "/");
    }

    /**
     * 判断请求路径是否需要管理员权限
     */
    private boolean requireAdmin(String uri) {
        if (uri.startsWith("/admin/")) {
            return true;
        }
        // user 模块：本人资料修改(/user/update)、按ID查询(selectById)允许登录用户；其余需管理员
        if (uri.startsWith("/user/") && !uri.startsWith("/user/update") && !uri.startsWith("/user/selectById")) {
            return true;
        }
        // category / notice 的写操作需管理员
        if (uri.startsWith("/category/") && !uri.startsWith("/category/select")) {
            return true;
        }
        if (uri.startsWith("/notice/") && !uri.startsWith("/notice/select")) {
            return true;
        }
        // activity 的写操作需管理员（阅读数+1 除外）
        if (uri.startsWith("/activity/") && !uri.startsWith("/activity/select") && !uri.contains("/updateReadCount")) {
            return true;
        }
        // 报名记录的管理端分页查询
        if (uri.startsWith("/activitySign/selectPage")) {
            return true;
        }
        // 举报处理、数据看板、我的举报列表外：仅管理员
        if (uri.startsWith("/report/") && (uri.contains("/handle") || uri.contains("/selectPage"))) {
            return true;
        }
        if (uri.startsWith("/dashboard/")) {
            return true;
        }
        // 评论的管理端查询/修改
        if (uri.startsWith("/comment/") && (uri.contains("/selectPage") || uri.contains("/selectAll") || uri.contains("/update"))) {
            return true;
        }
        return false;
    }
}
