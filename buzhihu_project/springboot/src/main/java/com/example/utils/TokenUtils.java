package com.example.utils;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.ObjectUtil;
import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.example.common.Constants;
import com.example.common.config.JwtProperties;
import com.example.common.enums.RoleEnum;
import com.example.entity.Account;
import com.example.service.AdminService;
import com.example.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Date;

/**
 * Token工具类
 */
@Component
public class TokenUtils {

    private static final Logger log = LoggerFactory.getLogger(TokenUtils.class);

    private static AdminService staticAdminService;
    private static UserService staticUserService;
    private static JwtProperties staticJwtProperties;

    @Resource
    AdminService adminService;

    @Resource
    UserService userService;

    @Resource
    JwtProperties jwtProperties;

    @PostConstruct
    public void setUserService() {
        staticAdminService = adminService;
        staticUserService = userService;
        staticJwtProperties = jwtProperties;
    }

    /**
     * 生成token（使用独立 JWT 密钥，不再以用户密码哈希作为签名密钥）
     */
    public static String createToken(String data, Integer tokenVersion) {
        return JWT.create().withAudience(data) // 将 userId-role 保存到 token 里面,作为载荷
                .withClaim("tv", tokenVersion == null ? 0 : tokenVersion)
                .withExpiresAt(DateUtil.offsetHour(new Date(), staticJwtProperties.getExpireHours())) // 有效期由配置决定
                .sign(Algorithm.HMAC256(staticJwtProperties.getSecret()));
    }

    /**
     * 获取当前登录的用户信息
     */
    public static Account getCurrentUser() {
        try {
            HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
            String token = request.getHeader(Constants.TOKEN);
            if (ObjectUtil.isNotEmpty(token)) {
                JWTVerifier verifier = JWT.require(Algorithm.HMAC256(staticJwtProperties.getSecret())).build();
                DecodedJWT jwt = verifier.verify(token);
                String userRole = jwt.getAudience().get(0);
                String userId = userRole.split("-")[0];  // 获取用户id
                String role = userRole.split("-")[1];    // 获取角色
                Account account;
                if (RoleEnum.ADMIN.name().equals(role)) {
                    account = staticAdminService.selectById(Integer.valueOf(userId));
                }else if (RoleEnum.USER.name().equals(role)) {
                    account = staticUserService.selectById(Integer.valueOf(userId));
                } else {
                    return new Account();
                }
                Integer claimVersion = jwt.getClaim("tv").asInt();
                int currentVersion = account == null || account.getTokenVersion() == null ? 0 : account.getTokenVersion();
                if (account == null || claimVersion == null || claimVersion != currentVersion) {
                    return new Account();
                }
                return account;
            }
        } catch (Exception e) {
            log.error("获取当前用户信息出错", e);
        }
        return new Account();  // 返回空的账号对象
    }
}
