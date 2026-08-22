package com.ry.ryaiagent.security;

import java.util.regex.Pattern;

/**
 * 安全错误信息脱敏工具
 * 防止服务器绝对路径、内部堆栈等敏感信息泄露到客户端
 * <p>
 * 使用场景：所有返回给前端（REST 响应 / SSE 事件）的错误信息都必须经过脱敏
 * log.error/warn 内部的 e.getMessage() 不需要脱敏（仅写服务器日志）
 */
public final class SecurityErrorSanitizer {

    private SecurityErrorSanitizer() {}

    /**
     * Windows 绝对路径：D:\  C:/ 等
     */
    private static final Pattern WINDOWS_PATH = Pattern.compile(
            "[A-Za-z]:[\\\\/][^\\s\"']*", Pattern.CASE_INSENSITIVE);

    /**
     * Unix 绝对路径：/opt/ /home/ /usr/ 等（排除合法 URL 的 /api/ /auth/）
     */
    private static final Pattern UNIX_PATH = Pattern.compile(
            "/(?:opt|home|usr|var|etc|tmp|root|srv|workspace|Users|workbuddy)[\\\\/][^\\s\"']*",
            Pattern.CASE_INSENSITIVE);

    /**
     * Windows 用户目录：C:\Users\xxx
     */
    private static final Pattern USER_DIR = Pattern.compile(
            "(?i)user\\.dir|user\\.home|java\\.io\\.tmpdir");

    /**
     * 对错误信息进行脱敏，替换磁盘绝对路径为 [PATH]
     *
     * @param message 原始错误信息（可能包含绝对路径）
     * @return 脱敏后的安全信息
     */
    public static String sanitize(String message) {
        if (message == null || message.isEmpty()) {
            return message;
        }
        String result = message;
        // 替换 Windows 路径
        result = WINDOWS_PATH.matcher(result).replaceAll("[PATH]");
        // 替换 Unix 路径
        result = UNIX_PATH.matcher(result).replaceAll("[PATH]");
        // 替换 Java 系统属性名
        result = USER_DIR.matcher(result).replaceAll("[REDACTED]");
        return result;
    }

    /**
     * 对错误信息脱敏，并提供友好的通用提示
     * 当原始信息过于技术化时，使用通用提示替代
     *
     * @param message       原始错误信息
     * @param fallbackError 当原始信息被完全脱敏时的兜底提示
     * @return 脱敏后的安全信息
     */
    public static String sanitize(String message, String fallbackError) {
        String sanitized = sanitize(message);
        if (sanitized == null || sanitized.isBlank()) {
            return fallbackError;
        }
        // 如果脱敏后只剩 [PATH] 或 [REDACTED]，返回兜底提示
        String cleaned = sanitized.replace("[PATH]", "").replace("[REDACTED]", "").trim();
        if (cleaned.isEmpty() || cleaned.length() < 3) {
            return fallbackError;
        }
        return sanitized;
    }
}
