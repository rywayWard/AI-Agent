package com.ry.ryaiagent.config;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Workspace 统一配置
 * 管理多用户工作目录、文件清理策略、安全校验
 *
 * 路径模板：{base-path}/{userId}/{agentType}/...
 * 默认用户：未传入 userId 时 fallback 为 "default"
 */
@Data
@Slf4j
@Configuration
@EnableScheduling
@ConfigurationProperties(prefix = "app.workspace")
public class WorkspaceConfig {

    /** Workspace 根路径 */
    private String basePath = System.getProperty("user.dir") + "/workspace";

    /** 文件保留天数（超过此天数的临时文件将被清理） */
    private int fileRetentionDays = 7;

    /** 是否启用定时清理 */
    private boolean enableScheduledClean = true;

    /** 默认用户 ID（本地调试/历史数据兼容） */
    public static final String DEFAULT_USER_ID = "default";

    /**
     * 获取用户工作目录绝对路径
     * 路径格式：{basePath}/{userId}/{agentType}
     *
     * @param userId    用户ID，null 或空时 fallback 为 "default"
     * @param agentType Agent 类型：code-craftsman / academic-researcher
     * @return 绝对路径字符串（已 normalize）
     */
    public String getUserWorkspacePath(String userId, String agentType) {
        String effectiveUserId = sanitizeUserId(userId);
        Path path = Paths.get(basePath, effectiveUserId, agentType).toAbsolutePath().normalize();
        return path.toString();
    }

    /**
     * 安全校验：检查目标路径是否属于指定用户的工作目录
     * 防止路径穿越攻击和跨用户越权访问
     *
     * @param targetPath 待校验的绝对路径
     * @param userId     当前用户 ID
     * @param agentType  Agent 类型
     * @return null 表示安全，非 null 为错误信息
     */
    public String validatePathBelongsToUser(String targetPath, String userId, String agentType) {
        String allowedBase = getUserWorkspacePath(userId, agentType);
        String normalizedTarget = Paths.get(targetPath).toAbsolutePath().normalize().toString();

        if (!normalizedTarget.startsWith(allowedBase)) {
            log.warn("Security: path outside user workspace blocked. userId={}, agentType={}, targetPath={}, allowedBase={}",
                    userId, agentType, normalizedTarget, allowedBase);
            return "Access denied: path outside your workspace. Target=" + normalizedTarget + ", Allowed=" + allowedBase;
        }
        return null;
    }

    /**
     * 获取用户 ID（清洗 + fallback）
     * 1. null/空 → "default"
     * 2. 去除前后空格
     * 3. 禁止路径穿越字符（.. / \）
     */
    private String sanitizeUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            return DEFAULT_USER_ID;
        }
        String sanitized = userId.trim();
        // 禁止路径穿越
        if (sanitized.contains("..") || sanitized.contains("/") || sanitized.contains("\\")) {
            log.warn("Invalid userId contains path traversal chars, fallback to default: {}", userId);
            return DEFAULT_USER_ID;
        }
        // 限制长度
        if (sanitized.length() > 64) {
            sanitized = sanitized.substring(0, 64);
        }
        return sanitized;
    }
}
