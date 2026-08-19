package com.ry.ryaiagent.tool;

import cn.hutool.core.io.FileUtil;
import cn.hutool.json.JSONUtil;
import com.ry.ryaiagent.config.WorkspaceConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 受限路径文件读取工具（多用户隔离版）
 * 只允许读取当前用户工作目录下的文件，禁止路径穿越和敏感文件读取
 * 路径模板：{base-path}/{userId}/code-craftsman/...
 */
@Slf4j
public class FileReadTool {

    /** Agent 类型 */
    private static final String AGENT_TYPE = "code-craftsman";

    /** 用户ID（多用户隔离） */
    private final String userId;

    /** Workspace 配置 */
    private final WorkspaceConfig workspaceConfig;

    /** 禁止读取的文件扩展名 */
    private static final List<String> BLOCKED_EXTENSIONS = List.of(
            ".env", ".key", ".pem", ".p12", ".pfx", ".jks", ".keystore", ".secret"
    );

    /** 禁止读取的文件名 */
    private static final List<String> BLOCKED_FILENAMES = List.of(
            ".env", ".gitcredentials", ".npmrc", ".pypirc", "credentials.json",
            "id_rsa", "id_ed25519", "id_ecdsa"
    );

    /**
     * 兼容旧版构造（userId=default）
     */
    public FileReadTool(String workspaceDir) {
        this.workspaceConfig = null;
        this.userId = WorkspaceConfig.DEFAULT_USER_ID;
    }

    /**
     * 多用户隔离版构造
     */
    public FileReadTool(String userId, WorkspaceConfig workspaceConfig) {
        this.workspaceConfig = workspaceConfig;
        this.userId = (userId != null && !userId.isBlank()) ? userId : WorkspaceConfig.DEFAULT_USER_ID;
    }

    /**
     * 获取当前用户的工作目录
     */
    private String getWorkspaceDir() {
        if (workspaceConfig != null) {
            return workspaceConfig.getUserWorkspacePath(userId, AGENT_TYPE);
        }
        // fallback：旧版逻辑（不应走到这里，但保证兼容）
        return Paths.get(System.getProperty("user.dir"), "workspace", AGENT_TYPE).toAbsolutePath().normalize().toString();
    }

    @Tool(description = "Read file content from the project workspace. " +
            "Supports reading specific line ranges for large files. " +
            "Path must be relative to the workspace directory.")
    public String readFile(
            @ToolParam(description = "File path relative to the workspace, e.g. src/main/java/com/example/Service.java") String filePath,
            @ToolParam(description = "Start line number (1-based), omit to read from beginning", required = false) Integer startLine,
            @ToolParam(description = "End line number (inclusive), omit to read to the end", required = false) Integer endLine
    ) {
        log.info("Reading file: userId={}, path={}, lines: {}-{}", userId, filePath, startLine, endLine);

        // 1. 安全校验
        String securityError = validatePath(filePath);
        if (securityError != null) {
            return buildResult(false, securityError, "", 0, filePath);
        }

        // 2. 解析绝对路径 + 用户隔离校验
        String workspaceDir = getWorkspaceDir();
        Path absolutePath = resolveAndValidate(filePath, workspaceDir);
        if (absolutePath == null) {
            return buildResult(false, "Path traversal detected or file not found", "", 0, filePath);
        }

        // 3. 多用户安全校验
        if (workspaceConfig != null) {
            String accessError = workspaceConfig.validatePathBelongsToUser(absolutePath.toString(), userId, AGENT_TYPE);
            if (accessError != null) {
                return buildResult(false, accessError, "", 0, filePath);
            }
        }

        // 4. 读取文件
        try {
            File file = absolutePath.toFile();
            if (!file.exists()) {
                return buildResult(false, "File not found: " + filePath, "", 0, filePath);
            }
            if (!file.isFile()) {
                return buildResult(false, "Path is not a file: " + filePath, "", 0, filePath);
            }

            String content = FileUtil.readUtf8String(file);
            String[] lines = content.split("\n");
            int totalLines = lines.length;

            int start = (startLine != null && startLine > 0) ? startLine : 1;
            int end = (endLine != null && endLine > 0) ? Math.min(endLine, totalLines) : totalLines;

            if (start > totalLines) {
                return buildResult(false, "Start line exceeds total lines (" + totalLines + ")", "", totalLines, filePath);
            }

            StringBuilder selectedContent = new StringBuilder();
            for (int i = start - 1; i < end; i++) {
                selectedContent.append(i + 1).append(" | ").append(lines[i]);
                if (i < end - 1) {
                    selectedContent.append("\n");
                }
            }

            return buildResult(true, "OK", selectedContent.toString(), totalLines, filePath);

        } catch (Exception e) {
            log.error("Error reading file {}: {}", filePath, e.getMessage());
            return buildResult(false, "Error reading file: " + e.getMessage(), "", 0, filePath);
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
                return "Reading files with extension " + blocked + " is not allowed";
            }
        }
        for (String blocked : BLOCKED_FILENAMES) {
            if (lowerPath.contains(blocked)) {
                return "Reading file " + blocked + " is not allowed";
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

    private String buildResult(boolean success, String message, String content, int totalLines, String filePath) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", success);
        result.put("message", message);
        result.put("content", content);
        result.put("totalLines", totalLines);
        result.put("filePath", filePath);
        try {
            return JSONUtil.toJsonStr(result);
        } catch (Exception e) {
            return "{\"success\":false,\"message\":\"" + message + "\"}";
        }
    }
}
