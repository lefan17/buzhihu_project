package com.example.common.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;

/**
 * 可疑路径拦截器（P0-1 的全局兜底）：
 * 在 Spring MVC 路由之前拒绝携带分号矩阵参数的请求，避免“拦截器看到的路径”与
 * “Spring 实际路由到的路径”不一致导致的鉴权绕过（如 /admin;x/selectPage）。
 * 所有正常业务接口都不使用矩阵参数，拒绝不会影响合法调用。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class SuspiciousPathFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String uri = request.getRequestURI();
        String lower = uri == null ? "" : uri.toLowerCase(Locale.ROOT);
        boolean suspicious = uri != null && (uri.indexOf(';') >= 0
                || lower.contains("%3b") || lower.contains("%5c") || uri.indexOf('\\') >= 0
                || uri.contains("//"));
        if (suspicious) {
            response.setStatus(HttpServletResponse.SC_OK);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":\"403\",\"msg\":\"无权限操作\",\"data\":null}");
            return;
        }
        filterChain.doFilter(request, response);
    }
}
