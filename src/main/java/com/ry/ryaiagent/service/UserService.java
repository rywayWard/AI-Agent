package com.ry.ryaiagent.service;

import com.ry.ryaiagent.entity.AppUser;
import com.ry.ryaiagent.entity.UserRole;
import com.ry.ryaiagent.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 用户管理服务
 * - 注册 / 查询 / 改密码
 * - 启动时自动创建管理员账号（如果不存在）
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class UserService implements ApplicationRunner {

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.auth.admin-username:admin}")
    private String adminUsername;

    @Value("${app.auth.admin-password:admin123}")
    private String adminPassword;

    // ────────────────────── 启动初始化 ──────────────────────

    @Override
    public void run(ApplicationArguments args) {
        initAdminUser();
    }

    /**
     * 首次启动自动创建管理员用户
     */
    @Transactional
    public void initAdminUser() {
        if (!appUserRepository.existsByUsername(adminUsername)) {
            AppUser admin = AppUser.builder()
                    .username(adminUsername)
                    .passwordHash(passwordEncoder.encode(adminPassword))
                    .role(UserRole.ADMIN)
                    .build();
            appUserRepository.save(admin);
            log.info("Initialized admin user: {}", adminUsername);
        } else {
            // 管理员已存在，检查是否需要更新密码（当环境变量 ADMIN_PASSWORD 变更时）
            Optional<AppUser> existing = appUserRepository.findByUsername(adminUsername);
            if (existing.isPresent() && !passwordEncoder.matches(adminPassword, existing.get().getPasswordHash())) {
                existing.get().setPasswordHash(passwordEncoder.encode(adminPassword));
                appUserRepository.save(existing.get());
                log.info("Updated admin password for user: {}", adminUsername);
            }
        }
    }

    // ────────────────────── 注册 ──────────────────────

    /**
     * 注册新用户
     * @return 注册成功的用户，或 null（用户名已存在）
     */
    @Transactional
    public AppUser register(String username, String password) {
        // 校验
        if (username == null || username.length() < 3 || username.length() > 20) {
            throw new IllegalArgumentException("用户名长度需在 3-20 之间");
        }
        if (!username.matches("^[a-zA-Z0-9_\\u4e00-\\u9fa5]+$")) {
            throw new IllegalArgumentException("用户名只能包含字母、数字、下划线、中文");
        }
        if (password == null || password.length() < 6) {
            throw new IllegalArgumentException("密码长度至少 6 位");
        }

        if (appUserRepository.existsByUsername(username)) {
            return null;
        }

        AppUser user = AppUser.builder()
                .username(username)
                .passwordHash(passwordEncoder.encode(password))
                .role(UserRole.USER)
                .build();
        AppUser saved = appUserRepository.save(user);
        log.info("User registered: {}", username);
        return saved;
    }

    // ────────────────────── 查询 ──────────────────────

    public Optional<AppUser> findByUsername(String username) {
        return appUserRepository.findByUsername(username);
    }

    /**
     * 用户列表（管理员用），脱敏返回
     */
    public List<Map<String, Object>> listUsers() {
        return appUserRepository.findAll().stream()
                .map(u -> Map.<String, Object>of(
                        "id", u.getId().toString(),
                        "username", u.getUsername(),
                        "role", u.getRole().name(),
                        "createdAt", u.getCreatedAt() != null ? u.getCreatedAt().toString() : ""
                ))
                .collect(Collectors.toList());
    }

    // ────────────────────── 改密码 ──────────────────────

    /**
     * 修改密码
     * @return true=成功, false=旧密码不匹配
     */
    @Transactional
    public boolean changePassword(String username, String oldPassword, String newPassword) {
        if (newPassword == null || newPassword.length() < 6) {
            throw new IllegalArgumentException("新密码长度至少 6 位");
        }

        Optional<AppUser> opt = appUserRepository.findByUsername(username);
        if (opt.isEmpty()) return false;

        AppUser user = opt.get();
        if (!passwordEncoder.matches(oldPassword, user.getPasswordHash())) {
            return false;
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        appUserRepository.save(user);
        log.info("Password changed for user: {}", username);
        return true;
    }

    // ────────────────────── 管理员操作 ──────────────────────

    /**
     * 管理员重置用户密码
     */
    @Transactional
    public boolean resetPassword(String username, String newPassword) {
        if (newPassword == null || newPassword.length() < 6) {
            throw new IllegalArgumentException("新密码长度至少 6 位");
        }

        Optional<AppUser> opt = appUserRepository.findByUsername(username);
        if (opt.isEmpty()) return false;

        AppUser user = opt.get();
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        appUserRepository.save(user);
        log.info("Admin reset password for user: {}", username);
        return true;
    }

    /**
     * 管理员删除用户
     */
    @Transactional
    public boolean deleteUser(String username) {
        if (adminUsername.equals(username)) {
            throw new IllegalArgumentException("不能删除管理员账号");
        }
        Optional<AppUser> opt = appUserRepository.findByUsername(username);
        if (opt.isEmpty()) return false;
        appUserRepository.deleteByUsername(username);
        log.info("Admin deleted user: {}", username);
        return true;
    }

    /**
     * 验证用户名密码
     */
    public AppUser authenticate(String username, String password) {
        Optional<AppUser> opt = appUserRepository.findByUsername(username);
        if (opt.isEmpty()) return null;
        AppUser user = opt.get();
        if (passwordEncoder.matches(password, user.getPasswordHash())) {
            return user;
        }
        return null;
    }
}
