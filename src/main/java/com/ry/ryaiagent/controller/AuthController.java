package com.ry.ryaiagent.controller;

import com.ry.ryaiagent.security.JwtUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 认证控制器
 * - POST /auth/login  → 登录获取 JWT
 * - GET  /auth/status → 检查认证状态
 */
@RestController
@RequestMapping("/auth")
@Tag(name = "Auth API", description = "认证接口")
@Slf4j
public class AuthController {

    private final JwtUtil jwtUtil;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.auth.admin-username}")
    private String adminUsername;

    // 管理员密码的 BCrypt 加密值，启动时初始化
    private String adminPasswordEncoded;

    public AuthController(JwtUtil jwtUtil, PasswordEncoder passwordEncoder,
                          @Value("${app.auth.admin-password}") String adminPassword) {
        this.jwtUtil = jwtUtil;
        this.passwordEncoder = passwordEncoder;
        // 启动时对明文密码做 BCrypt 加密
        this.adminPasswordEncoded = passwordEncoder.encode(adminPassword);
        log.info("AuthController initialized: admin user='{}'", adminUsername);
    }

    /**
     * 登录接口
     * POST /api/auth/login
     * Body: { "username": "admin", "password": "admin123" }
     * Response: { "token": "eyJ...", "userId": "admin", "expiresIn": 86400000 }
     */
    @Operation(summary = "用户登录", description = "验证用户名密码，返回 JWT Token")
    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody Map<String, String> body) {
        String username = body.get("username");
        String password = body.get("password");

        if (username == null || password == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Missing credentials",
                    "message", "请提供 username 和 password"
            ));
        }

        // 验证用户名 + 密码
        if (adminUsername.equals(username) && passwordEncoder.matches(password, adminPasswordEncoded)) {
            String token = jwtUtil.generateToken(username);
            log.info("Login success: user={}", username);
            return ResponseEntity.ok(Map.of(
                    "token", token,
                    "userId", username,
                    "expiresIn", 86400000
            ));
        }

        log.warn("Login failed: user={}", username);
        return ResponseEntity.status(401).body(Map.of(
                "error", "Invalid credentials",
                "message", "用户名或密码错误"
        ));
    }

    /**
     * 认证状态检查
     * GET /api/auth/status
     * 需携带 JWT Token
     */
    @Operation(summary = "认证状态", description = "检查当前 JWT Token 是否有效")
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestParam(value = "token", required = false) String queryToken) {

        String token = null;
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            token = authHeader.substring(7);
        } else if (queryToken != null) {
            token = queryToken;
        }

        if (token != null && jwtUtil.validateToken(token)) {
            String userId = jwtUtil.getUserIdFromToken(token);
            return ResponseEntity.ok(Map.of(
                    "authenticated", true,
                    "userId", userId
            ));
        }

        return ResponseEntity.ok(Map.of(
                "authenticated", false,
                "message", "未提供有效的 Token"
        ));
    }
}
