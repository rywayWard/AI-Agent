package com.ry.ryaiagent.tool;

import cn.hutool.core.io.FileUtil;
import cn.hutool.json.JSONUtil;
import com.ry.ryaiagent.config.WorkspaceConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 受限路径文件写入工具（多用户隔离版）
 * 只允许写入当前用户工作目录下的文件，禁止路径穿越和敏感文件写入
 * 路径模板：{base-path}/{userId}/code-craftsman/...
 */
@Slf4j
public class FileWriteTool {

    /** Agent 类型 */
    private static final String AGENT_TYPE = "code-craftsman";

    /** 用户ID（多用户隔离） */
    private final String userId;

    /** Workspace 配置 */
    private final WorkspaceConfig workspaceConfig;

    /** 最大写入文件大小 1MB */
    private static final long MAX_FILE_SIZE = 1024 * 1024;

    /** 禁止写入的文件扩展名 */
    private static final List<String> BLOCKED_EXTENSIONS = List.of(
            ".env", ".key", ".pem", ".p12", ".sh", ".bat", ".cmd", ".ps1", ".exe", ".dll"
    );

    /**
     * 兼容旧版构造（userId=default）
     */
    public FileWriteTool(String workspaceDir) {
        this.workspaceConfig = null;
        this.userId = WorkspaceConfig.DEFAULT_USER_ID;
    }

    /**
     * 多用户隔离版构造
     */
    public FileWriteTool(String userId, WorkspaceConfig workspaceConfig) {
        this.workspaceConfig = workspaceConfig;
        this.userId = (userId != null && !userId.isBlank()) ? userId : WorkspaceConfig.DEFAULT_USER_ID;
    }

    private String getWorkspaceDir() {
        if (workspaceConfig != null) {
            return workspaceConfig.getUserWorkspacePath(userId, AGENT_TYPE);
        }
        return Paths.get(System.getProperty("user.dir"), "workspace", AGENT_TYPE).toAbsolutePath().normalize().toString();
    }

    @Tool(description = "Write content to a file in the project workspace. " +
            "By default, does not overwrite existing files unless overwrite=true. " +
            "Path must be relative to the workspace directory. Max file size: 1MB.")
    public String writeFile(
            @ToolParam(description = "File path relative to the workspace, e.g. src/main/java/com/example/NewService.java") String filePath,
            @ToolParam(description = "Complete file content to write") String content,
            @ToolParam(description = "Whether to overwrite existing file, default false", required = false) Boolean overwrite
    ) {
        log.info("Writing file: userId={}, path={}, overwrite={}, content length: {}", userId, filePath, overwrite, content.length());

        // 1. 安全校验
        String securityError = validatePath(filePath);
        if (securityError != null) {
            return buildResult(false, securityError, filePath, 0);
        }

        // 2. 大小校验
        if (content.length() > MAX_FILE_SIZE) {
            return buildResult(false, "Content exceeds max file size (1MB)", filePath, 0);
        }

        // 3. 解析绝对路径 + 用户隔离校验
        String workspaceDir = getWorkspaceDir();
        Path absolutePath = resolveAndValidate(filePath, workspaceDir);
        if (absolutePath == null) {
            return buildResult(false, "Path traversal detected", filePath, 0);
        }

        // 4. 多用户安全校验
        if (workspaceConfig != null) {
            String accessError = workspaceConfig.validatePathBelongsToUser(absolutePath.toString(), userId, AGENT_TYPE);
            if (accessError != null) {
                return buildResult(false, accessError, filePath, 0);
            }
        }

        // 5. 覆盖校验
        java.io.File file = absolutePath.toFile();
        if (file.exists() && !Boolean.TRUE.equals(overwrite)) {
            return buildResult(false, "File already exists: " + filePath + ". Set overwrite=true to replace.", filePath, 0);
        }

        // 6. 写入文件
        try {
            FileUtil.mkdir(absolutePath.getParent().toFile());
            FileUtil.writeUtf8String(content, file);
            int linesWritten = content.split("\n").length;
            log.info("File written successfully: userId={}, path={}, {} lines", userId, filePath, linesWritten);
            return buildResult(true, "File written successfully", filePath, linesWritten);

        } catch (Exception e) {
            log.error("Error writing file {}: {}", filePath, e.getMessage());
            return buildResult(false, "Error writing file: " + e.getMessage(), filePath, 0);
        }
    }

    private String validatePath(String filePath) {
        if (filePath.contains("..") || filePath.contains("~")) {
            return "Path traversal not allowed";
        }
        if (Paths.get(filePath).isAbsolute()) {
            return "Absolute paths not allowed, use relative paths";
        }
        String lowerPath = filePath.toLowerCase();
        for (String blocked : BLOCKED_EXTENSIONS) {
            if (lowerPath.endsWith(blocked)) {
                return "Writing files with extension " + blocked + " is not allowed";
            }
        }
        return null;
    }

    private Path resolveAndValidate(String filePath, String workspaceDir) {
        try {
            Path resolved = Paths.get(workspaceDir, filePath).toAbsolutePath().normalize();
            if (!resolved.startsWith(workspaceDir)) {
                log.warn("Path traversal detected: {} resolves to {}", filePath, resolved);
                return null;
            }
            return resolved;
        } catch (Exception e) {
            return null;
        }
    }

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
