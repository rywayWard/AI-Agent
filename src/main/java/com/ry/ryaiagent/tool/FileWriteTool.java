package com.ry.ryaiagent.tool;

import cn.hutool.core.io.FileUtil;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 受限路径文件写入工具
 * 只允许写入工作目录下的文件，禁止路径穿越和敏感文件写入
 * 新增用户确认校验（覆盖已有文件时需确认）
 */
@Slf4j
public class FileWriteTool {

    /** 允许写入的根目录 */
    private final String workspaceDir;

    /** 最大写入文件大小 1MB */
    private static final long MAX_FILE_SIZE = 1024 * 1024;

    /** 禁止写入的文件扩展名 */
    private static final List<String> BLOCKED_EXTENSIONS = List.of(
            ".env", ".key", ".pem", ".p12", ".sh", ".bat", ".cmd", ".ps1", ".exe", ".dll"
    );

    public FileWriteTool(String workspaceDir) {
        this.workspaceDir = Paths.get(workspaceDir).toAbsolutePath().normalize().toString();
    }

    @Tool(description = "Write content to a file in the project workspace. " +
            "By default, does not overwrite existing files unless overwrite=true. " +
            "Path must be relative to the workspace directory. Max file size: 1MB.")
    public String writeFile(
            @ToolParam(description = "File path relative to the workspace, e.g. src/main/java/com/example/NewService.java") String filePath,
            @ToolParam(description = "Complete file content to write") String content,
            @ToolParam(description = "Whether to overwrite existing file, default false", required = false) Boolean overwrite
    ) {
        log.info("Writing file: {}, overwrite: {}, content length: {}", filePath, overwrite, content.length());

        // 1. 安全校验
        String securityError = validatePath(filePath);
        if (securityError != null) {
            return buildResult(false, securityError, filePath, 0);
        }

        // 2. 大小校验
        if (content.length() > MAX_FILE_SIZE) {
            return buildResult(false, "Content exceeds max file size (1MB)", filePath, 0);
        }

        // 3. 解析绝对路径
        Path absolutePath = resolveAndValidate(filePath);
        if (absolutePath == null) {
            return buildResult(false, "Path traversal detected", filePath, 0);
        }

        // 4. 覆盖校验
        java.io.File file = absolutePath.toFile();
        if (file.exists() && !Boolean.TRUE.equals(overwrite)) {
            return buildResult(false, "File already exists: " + filePath + ". Set overwrite=true to replace.", filePath, 0);
        }

        // 5. 写入文件
        try {
            // 确保父目录存在
            FileUtil.mkdir(absolutePath.getParent().toFile());
            // 写入内容
            FileUtil.writeUtf8String(content, file);
            // 统计行数
            int linesWritten = content.split("\n").length;
            log.info("File written successfully: {}, {} lines", filePath, linesWritten);
            return buildResult(true, "File written successfully", filePath, linesWritten);

        } catch (Exception e) {
            log.error("Error writing file {}: {}", filePath, e.getMessage());
            return buildResult(false, "Error writing file: " + e.getMessage(), filePath, 0);
        }
    }

    /**
     * 安全校验：检查路径是否合法
     */
    private String validatePath(String filePath) {
        // 禁止路径穿越
        if (filePath.contains("..") || filePath.contains("~")) {
            return "Path traversal not allowed";
        }
        // 禁止绝对路径
        if (Paths.get(filePath).isAbsolute()) {
            return "Absolute paths not allowed, use relative paths";
        }
        // 禁止敏感文件
        String lowerPath = filePath.toLowerCase();
        for (String blocked : BLOCKED_EXTENSIONS) {
            if (lowerPath.endsWith(blocked)) {
                return "Writing files with extension " + blocked + " is not allowed";
            }
        }
        return null;
    }

    /**
     * 解析并验证路径（确保在工作目录内）
     */
    private Path resolveAndValidate(String filePath) {
        try {
            Path resolved = Paths.get(workspaceDir, filePath).toAbsolutePath().normalize();
            // 确保解析后的路径在工作目录下
            if (!resolved.startsWith(workspaceDir)) {
                log.warn("Path traversal detected: {} resolves to {}", filePath, resolved);
                return null;
            }
            return resolved;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 构建写入结果 JSON
     */
    private String buildResult(boolean success, String message, String filePath, int linesWritten) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", success);
        result.put("message", message);
        result.put("filePath", filePath);
        result.put("linesWritten", linesWritten);
        try {
            return JSONUtil.toJsonStr(result);
        } catch (Exception e) {
            return "{\"success\":false,\"message\":\"" + message + "\"}";
        }
    }
}
