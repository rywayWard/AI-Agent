package com.ry.ryaiagent.controller;

import com.ry.ryaiagent.config.WorkspaceConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 文件下载控制器
 * 允许已认证用户下载自己 workspace 下的文件（代码、报告、PDF 等）
 *
 * 安全约束：
 * - 必须登录（JWT）
 * - 路径必须在当前用户 workspace 内（跨用户越权防护）
 * - 路径穿越防护（..）
 * - 敏感文件禁止下载
 */
@RestController
@RequestMapping("/workspace")
@Tag(name = "File Download API", description = "文件下载接口")
@Slf4j
public class FileDownloadController {

    private final WorkspaceConfig workspaceConfig;

    /** 禁止下载的文件扩展名（密钥/凭证类） */
    private static final List<String> BLOCKED_EXTENSIONS = List.of(
            ".env", ".key", ".pem", ".p12", ".pfx", ".jks", ".keystore", ".secret"
    );

    /** 禁止下载的文件名 */
    private static final List<String> BLOCKED_FILENAMES = List.of(
            ".env", ".gitcredentials", ".npmrc", ".pypirc", "credentials.json",
            "id_rsa", "id_ed25519", "id_ecdsa"
    );

    public FileDownloadController(WorkspaceConfig workspaceConfig) {
        this.workspaceConfig = workspaceConfig;
    }

    /**
     * GET /api/workspace/download?path=reports/xxx.pdf&agentType=academic-researcher
     *
     * @param path      文件相对路径（相对于用户 workspace 目录）
     * @param agentType Agent 类型：code-craftsman / academic-researcher
     */
    @Operation(summary = "下载文件", description = "下载当前用户 workspace 下的文件（代码、报告、PDF等）")
    @GetMapping("/download")
    public ResponseEntity<?> downloadFile(
            @RequestParam("path") String path,
            @RequestParam(value = "agentType", defaultValue = "code-craftsman") String agentType) {

        String userId = getCurrentUserId();
        log.info("File download request: userId={}, agentType={}, path={}", userId, agentType, path);

        // 1. 路径穿越防护
        if (path.contains("..") || path.contains("~")) {
            return ResponseEntity.badRequest().body(errorResult("PATH_TRAVERSAL", "路径包含非法字符"));
        }

        // 2. 敏感文件黑名单
        String lowerPath = path.toLowerCase();
        for (String blocked : BLOCKED_EXTENSIONS) {
            if (lowerPath.endsWith(blocked)) {
                return ResponseEntity.status(403).body(errorResult("FORBIDDEN_FILE", "不允许下载该类型文件: " + blocked));
            }
        }
        for (String blocked : BLOCKED_FILENAMES) {
            if (lowerPath.contains(blocked)) {
                return ResponseEntity.status(403).body(errorResult("FORBIDDEN_FILE", "不允许下载敏感文件: " + blocked));
            }
        }

        // 3. 解析绝对路径
        String userWorkspace = workspaceConfig.getUserWorkspacePath(userId, agentType);
        Path absolutePath = Paths.get(userWorkspace, path).toAbsolutePath().normalize();

        // 4. 二次路径穿越校验（normalize 后检查是否仍在 workspace 内）
        if (!absolutePath.startsWith(userWorkspace)) {
            log.warn("Path traversal detected: userId={}, path={}, resolved={}", userId, path, absolutePath);
            return ResponseEntity.status(403).body(errorResult("PATH_TRAVERSAL", "路径越权访问被拒绝"));
        }

        // 5. 多用户隔离校验（复用 WorkspaceConfig 统一校验）
        String accessError = workspaceConfig.validatePathBelongsToUser(absolutePath.toString(), userId, agentType);
        if (accessError != null) {
            return ResponseEntity.status(403).body(errorResult("ACCESS_DENIED", accessError));
        }

        // 6. 文件存在性检查
        if (!Files.exists(absolutePath) || !Files.isRegularFile(absolutePath)) {
            return ResponseEntity.status(404).body(errorResult("FILE_NOT_FOUND", "文件不存在: " + path));
        }

        // 7. 返回文件流
        try {
            Resource resource = new FileSystemResource(absolutePath);
            String contentType = probeContentType(absolutePath);
            String fileName = absolutePath.getFileName().toString();

            // Content-Disposition: 支持中文文件名（RFC 5987）
            String encodedFileName = URLEncoder.encode(fileName, StandardCharsets.UTF_8)
                    .replace("+", "%20");

            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(contentType))
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"" + encodedFileName + "\"; filename*=UTF-8''" + encodedFileName)
                    .header(HttpHeaders.CONTENT_LENGTH, String.valueOf(Files.size(absolutePath)))
                    .body(resource);

        } catch (Exception e) {
            log.error("File download error: userId={}, path={}, error={}", userId, path, e.getMessage());
            return ResponseEntity.internalServerError().body(errorResult("IO_ERROR", "文件读取失败，请重试"));
        }
    }

    /**
     * GET /api/workspace/list?agentType=academic-researcher
     * 列出当前用户 workspace 下的文件清单
     */
    @Operation(summary = "列出文件", description = "列出当前用户 workspace 下的文件")
    @GetMapping("/list")
    public ResponseEntity<?> listFiles(
            @RequestParam(value = "agentType", defaultValue = "code-craftsman") String agentType,
            @RequestParam(value = "subDir", required = false) String subDir) {

        String userId = getCurrentUserId();
        String userWorkspace = workspaceConfig.getUserWorkspacePath(userId, agentType);

        Path listPath;
        if (subDir != null && !subDir.isBlank()) {
            // 子目录也要做安全校验
            if (subDir.contains("..") || subDir.contains("~")) {
                return ResponseEntity.badRequest().body(errorResult("PATH_TRAVERSAL", "路径包含非法字符"));
            }
            listPath = Paths.get(userWorkspace, subDir).toAbsolutePath().normalize();
        } else {
            listPath = Paths.get(userWorkspace).toAbsolutePath().normalize();
        }

        // 路径安全校验
        if (!listPath.startsWith(userWorkspace)) {
            return ResponseEntity.status(403).body(errorResult("PATH_TRAVERSAL", "路径越权访问被拒绝"));
        }

        if (!Files.exists(listPath) || !Files.isDirectory(listPath)) {
            return ResponseEntity.ok(List.of());
        }

        try {
            List<Map<String, Object>> fileList = Files.list(listPath)
                    .filter(p -> !p.getFileName().toString().startsWith(".")) // 隐藏文件不展示
                    .map(p -> {
                        Map<String, Object> info = new HashMap<>();
                        info.put("name", p.getFileName().toString());
                        info.put("isDirectory", Files.isDirectory(p));
                        try {
                            info.put("size", Files.isRegularFile(p) ? Files.size(p) : 0);
                            info.put("lastModified", Files.getLastModifiedTime(p).toMillis());
                        } catch (Exception e) {
                            info.put("size", 0);
                            info.put("lastModified", 0);
                        }
                        // 生成下载相对路径（只对文件）
                        if (Files.isRegularFile(p)) {
                            String relative = userWorkspace.length() < p.toString().length()
                                    ? p.toString().substring(userWorkspace.length() + 1).replace('\\', '/')
                                    : p.getFileName().toString();
                            info.put("downloadPath", relative);
                        }
                        return info;
                    })
                    .toList();

            return ResponseEntity.ok(fileList);

        } catch (Exception e) {
            log.error("List files error: userId={}, path={}, error={}", userId, listPath, e.getMessage());
            return ResponseEntity.internalServerError().body(errorResult("IO_ERROR", "读取文件列表失败"));
        }
    }

    // ────────────────────── 辅助方法 ──────────────────────

    private String getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : WorkspaceConfig.DEFAULT_USER_ID;
    }

    private Map<String, Object> errorResult(String code, String message) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", false);
        result.put("errorCode", code);
        result.put("message", message);
        return result;
    }

    private String probeContentType(Path path) {
        try {
            String detected = Files.probeContentType(path);
            if (detected != null && !detected.isEmpty()) {
                return detected;
            }
        } catch (Exception ignored) {
        }
        // fallback 常见类型
        String name = path.getFileName().toString().toLowerCase();
        if (name.endsWith(".pdf")) return "application/pdf";
        if (name.endsWith(".md")) return "text/markdown";
        if (name.endsWith(".html") || name.endsWith(".htm")) return "text/html";
        if (name.endsWith(".py")) return "text/x-python";
        if (name.endsWith(".java")) return "text/x-java-source";
        if (name.endsWith(".js") || name.endsWith(".ts")) return "text/javascript";
        if (name.endsWith(".json")) return "application/json";
        if (name.endsWith(".txt")) return "text/plain";
        if (name.endsWith(".csv")) return "text/csv";
        if (name.endsWith(".zip")) return "application/zip";
        return "application/octet-stream";
    }
}
