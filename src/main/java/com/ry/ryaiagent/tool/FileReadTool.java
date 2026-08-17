package com.ry.ryaiagent.tool;

import cn.hutool.core.io.FileUtil;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 受限路径文件读取工具
 * 只允许读取工作目录下的文件，禁止路径穿越和敏感文件读取
 */
@Slf4j
public class FileReadTool {

    /** 允许读取的根目录 */
    private final String workspaceDir;

    /** 禁止读取的文件扩展名 */
    private static final List<String> BLOCKED_EXTENSIONS = List.of(
            ".env", ".key", ".pem", ".p12", ".pfx", ".jks", ".keystore", ".secret"
    );

    /** 禁止读取的文件名 */
    private static final List<String> BLOCKED_FILENAMES = List.of(
            ".env", ".gitcredentials", ".npmrc", ".pypirc", "credentials.json",
            "id_rsa", "id_ed25519", "id_ecdsa"
    );

    public FileReadTool(String workspaceDir) {
        this.workspaceDir = Paths.get(workspaceDir).toAbsolutePath().normalize().toString();
    }

    @Tool(description = "Read file content from the project workspace. " +
            "Supports reading specific line ranges for large files. " +
            "Path must be relative to the workspace directory.")
    public String readFile(
            @ToolParam(description = "File path relative to the workspace, e.g. src/main/java/com/example/Service.java") String filePath,
            @ToolParam(description = "Start line number (1-based), omit to read from beginning", required = false) Integer startLine,
            @ToolParam(description = "End line number (inclusive), omit to read to the end", required = false) Integer endLine
    ) {
        log.info("Reading file: {}, lines: {}-{}", filePath, startLine, endLine);

        // 1. 安全校验
        String securityError = validatePath(filePath);
        if (securityError != null) {
            return buildResult(false, securityError, "", 0, filePath);
        }

        // 2. 解析绝对路径
        Path absolutePath = resolveAndValidate(filePath);
        if (absolutePath == null) {
            return buildResult(false, "Path traversal detected or file not found", "", 0, filePath);
        }

        // 3. 读取文件
        try {
            File file = absolutePath.toFile();
            if (!file.exists()) {
                return buildResult(false, "File not found: " + filePath, "", 0, filePath);
            }
            if (!file.isFile()) {
                return buildResult(false, "Path is not a file: " + filePath, "", 0, filePath);
            }

            // 读取全部内容
            String content = FileUtil.readUtf8String(file);
            String[] lines = content.split("\n");
            int totalLines = lines.length;

            // 按行范围截取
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
     * 构建读取结果 JSON
     */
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
