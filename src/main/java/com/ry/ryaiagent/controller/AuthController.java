package com.ry.ryaiagent.controller;

import com.ry.ryaiagent.entity.AppUser;
import com.ry.ryaiagent.security.JwtUtil;
import com.ry.ryaiagent.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 认证控制器
 * - POST /auth/login     → 登录获取 JWT
 * - POST /auth/register  → 注册新用户
 * - GET  /auth/users     → 用户列表（管理员）
 * - PUT  /auth/password  → 修改密码
 * - PUT  /auth/reset-pwd → 重置密码（管理员）
 * - DELETE /auth/users/{username} → 删除用户（管理员）
 * - GET  /auth/status    → 检查认证状态
 */
@RestController
@RequestMapping("/auth")
@Tag(name = "Auth API", description = "认证与用户管理接口")
@Slf4j
@RequiredArgsConstructor
public class AuthController {

    private final JwtUtil jwtUtil;
    private final UserService userService;

    /**
     * 登录接口
     * POST /api/auth/login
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

        AppUser user = userService.authenticate(username, password);
        if (user != null) {
            String token = jwtUtil.generateToken(user.getUsername(), user.getRole().name());
            log.info("Login success: user={}, role={}", username, user.getRole());
            return ResponseEntity.ok(Map.of(
                    "token", token,
                    "userId", user.getUsername(),
                    "role", user.getRole().name(),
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
     * 注册接口
     * POST /api/auth/register
     */
    @Operation(summary = "用户注册", description = "注册新用户（默认为 USER 角色）")
    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@RequestBody Map<String, String> body) {
        String username = body.get("username");
        String password = body.get("password");

        if (username == null || password == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Missing fields",
                    "message", "请提供 username 和 password"
            ));
        }

        try {
            AppUser user = userService.register(username, password);
            if (user == null) {
                return ResponseEntity.status(409).body(Map.of(
                        "error", "Username exists",
                        "message", "用户名已被占用"
                ));
            }

            // 注册成功后自动登录
            String token = jwtUtil.generateToken(user.getUsername(), user.getRole().name());
            log.info("Register success: user={}", username);
            return ResponseEntity.ok(Map.of(
                    "token", token,
                    "userId", user.getUsername(),
                    "role", user.getRole().name(),
                    "expiresIn", 86400000
            ));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Validation failed",
                    "message", e.getMessage()
            ));
        }
    }

    /**
     * 用户列表（管理员）
     * GET /api/auth/users
     */
    @Operation(summary = "用户列表", description = "管理员查看所有用户")
    @GetMapping("/users")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> listUsers() {
        return ResponseEntity.ok(userService.listUsers());
    }

    /**
     * 修改密码
     * PUT /api/auth/password
     */
    @Operation(summary = "修改密码", description = "修改当前用户密码")
    @PutMapping("/password")
    public ResponseEntity<Map<String, Object>> changePassword(@RequestBody Map<String, String> body) {
        String oldPassword = body.get("oldPassword");
        String newPassword = body.get("newPassword");

        if (oldPassword == null || newPassword == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Missing fields",
                    "message", "请提供 oldPassword 和 newPassword"
            ));
        }

        String userId = getCurrentUserId();
        try {
            boolean success = userService.changePassword(userId, oldPassword, newPassword);
            if (success) {
                return ResponseEntity.ok(Map.of("success", true, "message", "密码修改成功"));
            }
            return ResponseEntity.status(401).body(Map.of(
                    "error", "Invalid password",
                    "message", "旧密码不正确"
            ));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Validation failed",
                    "message", e.getMessage()
            ));
        }
    }

    /**
     * 重置密码（管理员）
     * PUT /api/auth/reset-pwd
     */
    @Operation(summary = "重置密码", description = "管理员重置指定用户密码")
    @PutMapping("/reset-pwd")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> resetPassword(@RequestBody Map<String, String> body) {
        String username = body.get("username");
        String newPassword = body.get("newPassword");

        if (username == null || newPassword == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Missing fields",
                    "message", "请提供 username 和 newPassword"
            ));
        }

        try {
            boolean success = userService.resetPassword(username, newPassword);
            if (success) {
                return ResponseEntity.ok(Map.of("success", true, "message", "密码重置成功"));
            }
            return ResponseEntity.status(404).body(Map.of("error", "User not found", "message", "用户不存在"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Validation failed", "message", e.getMessage()));
        }
    }

    /**
     * 删除用户（管理员）
     * DELETE /api/auth/users/{username}
     */
    @Operation(summary = "删除用户", description = "管理员删除指定用户")
    @DeleteMapping("/users/{username}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> deleteUser(@PathVariable String username) {
        try {
            boolean success = userService.deleteUser(username);
            if (success) {
                return ResponseEntity.ok(Map.of("success", true, "message", "用户已删除"));
            }
            return ResponseEntity.status(404).body(Map.of("error", "User not found", "message", "用户不存在"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Forbidden", "message", e.getMessage()));
        }
    }

    /**
     * 认证状态检查
     * GET /api/auth/status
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
            String role = jwtUtil.getRoleFromToken(token);
            return ResponseEntity.ok(Map.of(
                    "authenticated", true,
                    "userId", userId,
                    "role", role != null ? role : "USER"
            ));
        }

        return ResponseEntity.ok(Map.of(
                "authenticated", false,
                "message", "未提供有效的 Token"
        ));
    }

    // ────────────────────── 工具方法 ──────────────────────

    private String getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "unknown";
    }
}
