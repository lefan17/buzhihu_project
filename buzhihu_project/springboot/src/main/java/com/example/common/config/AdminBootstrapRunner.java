package com.example.common.config;

import cn.hutool.core.util.StrUtil;
import com.example.entity.Admin;
import com.example.service.AdminService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.util.List;

/**
 * 首次管理员引导：空库首次部署时，通过环境变量 ADMIN_BOOTSTRAP_USERNAME / ADMIN_BOOTSTRAP_PASSWORD
 * 创建一个管理员，生产不再依赖导入 manager.sql 种子账号。
 * <ul>
 *   <li>admin 表已有任何管理员 → 直接跳过（即使配置仍在，也不会重复创建或重置密码）；</li>
 *   <li>admin 表为空且两个变量都未配置 → 跳过并打印提示（空库允许启动，便于迁移/测试）；</li>
 *   <li>admin 表为空且只配置了其中一个 → 启动失败，明确指出缺少哪个变量；</li>
 *   <li>admin 表为空且两者已配置 → 复用 {@link AdminService#add(Admin)}（用户名格式、强密码、BCrypt 加盐、
 *       唯一性、role=ADMIN、tokenVersion=0）创建管理员。</li>
 * </ul>
 * 日志与异常信息不打印密码；初始化完成后请从环境变量/密钥配置中移除 ADMIN_BOOTSTRAP_PASSWORD。
 * 重复执行是幂等的：第二次启动时 admin 表不再为空，直接跳过。
 */
@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    @Resource
    private AdminService adminService;

    @Value("${app.bootstrap.admin-username:}")
    private String adminUsername;

    @Value("${app.bootstrap.admin-password:}")
    private String adminPassword;

    @Override
    public void run(ApplicationArguments args) {
        bootstrap();
    }

    /**
     * 执行首次管理员引导。返回 true 表示本次新建了管理员，false 表示跳过。
     * 配置不完整、用户名格式非法或密码强度不足时抛出异常使应用启动失败（fail-fast）。
     */
    public boolean bootstrap() {
        List<Admin> existing = adminService.selectAll(null);
        if (existing != null && !existing.isEmpty()) {
            log.info("admin 表已有 {} 个管理员，跳过首次管理员引导", existing.size());
            return false;
        }
        boolean hasUsername = StrUtil.isNotBlank(adminUsername);
        boolean hasPassword = StrUtil.isNotBlank(adminPassword);
        if (!hasUsername && !hasPassword) {
            log.warn("admin 表为空且未配置 ADMIN_BOOTSTRAP_USERNAME / ADMIN_BOOTSTRAP_PASSWORD，跳过首次管理员引导；"
                    + "如需通过环境变量创建首个管理员，请同时设置这两个变量后重启");
            return false;
        }
        if (!hasUsername || !hasPassword) {
            String missing = hasUsername ? "ADMIN_BOOTSTRAP_PASSWORD" : "ADMIN_BOOTSTRAP_USERNAME";
            throw new IllegalStateException("首次管理员引导配置不完整：缺少 " + missing
                    + "（admin 表为空时需要同时设置 ADMIN_BOOTSTRAP_USERNAME 与 ADMIN_BOOTSTRAP_PASSWORD）");
        }
        Admin admin = new Admin();
        admin.setUsername(adminUsername.trim());
        // 密码不做 trim，按用户配置原样交 AdminService 校验强度并 BCrypt 加密；日志不输出密码
        admin.setPassword(adminPassword);
        Integer id = adminService.add(admin);
        log.info("已通过 ADMIN_BOOTSTRAP_USERNAME 创建首个管理员 '{}'（id={}）；"
                + "请立即从环境变量/密钥配置中移除 ADMIN_BOOTSTRAP_PASSWORD，并用该账号登录", admin.getUsername(), id);
        return true;
    }
}
