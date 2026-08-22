package com.ry.ryaiagent.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 基于用户的速率限制过滤器
 * 防止 Token 费用爆炸：每个用户每分钟最多允许 rateLimit 次请求
 * <p>
 * 实现方式：滑动窗口 + 令牌桶（简单版），无需额外依赖
 * 限流粒度：按 userId（从 JWT 解析）隔离
 * 仅对 Agent 对话接口限流，登录/注册/静态资源不限
 */
@Component
@Slf4j
public class RateLimitFilter extends OncePerRequestFilter {

    @Value("${app.auth.rate-limit:30}")
    private int rateLimit;

    @Value("${app.auth.rate-limit-enabled:true}")
    private boolean enabled;

    /**
     * 不限流的路径前缀
     */
    private static final String[] EXCLUDED_PATHS = {
            "/auth/", "/doc.html", "/swagger-ui", "/v3/api-docs",
            "/webjars", "/swagger-resources", "/actuator"
    };

    /**
     * 用户速率记录：userId → RateBucket
     */
    private final ConcurrentHashMap<String, RateBucket> buckets = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!enabled) {
            filterChain.doFilter(request, response);
            return;
        }

        // 不限流的路径直接放行
        String uri = request.getRequestURI();
        for (String excluded : EXCLUDED_PATHS) {
            if (uri.contains(excluded)) {
                filterChain.doFilter(request, response);
                return;
            }
        }

        // OPTIONS 预检放行
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        // 获取当前用户 ID（JWT 已解析存储在 SecurityContext）
        String userId = getCurrentUserId(request);
        if (userId == null || "anonymousUser".equals(userId)) {
            // 未认证用户走 Security 的 401 处理，这里不管
            filterChain.doFilter(request, response);
            return;
        }

        // 限流检查
        RateBucket bucket = buckets.computeIfAbsent(userId, k -> new RateBucket(rateLimit));
        if (!bucket.tryConsume()) {
            log.warn("Rate limit exceeded: userId={}, uri={}", userId, uri);
            response.setStatus(429);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"Rate limit exceeded\",\"message\":\"请求过于频繁，请稍后再试\"}");
            return;
        }

        filterChain.doFilter(request, response);
    }

    /**
     * 从 SecurityContext 获取当前用户 ID
     * 如果 JWT 还没解析（本过滤器在 JWT filter 之前），则从 request attribute 获取
     */
    private String getCurrentUserId(HttpServletRequest request) {
        // 优先从 SecurityContext 获取（JWT Filter 已解析）
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal())) {
            return auth.getName();
        }
        return null;
    }

    /**
     * 简单令牌桶：固定窗口 + 每分钟重置
     */
    static class RateBucket {
        private final int maxTokens;
        private int tokens;
        private long windowStartMs;

        RateBucket(int maxTokens) {
            this.maxTokens = maxTokens;
            this.tokens = maxTokens;
            this.windowStartMs = System.currentTimeMillis();
        }

        synchronized boolean tryConsume() {
            long now = System.currentTimeMillis();
            // 60秒窗口重置
            if (now - windowStartMs >= 60_000) {
                tokens = maxTokens;
                windowStartMs = now;
            }
            if (tokens > 0) {
                tokens--;
                return true;
            }
            return false;
        }
    }
}
