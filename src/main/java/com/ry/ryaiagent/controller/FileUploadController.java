package com.ry.ryaiagent.controller;

import com.ry.ryaiagent.config.WorkspaceConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 通用文件上传控制器
 * 接收 PDF 文件上传，写入 workspace 目录，返回服务器本地路径
 * 安全约束：仅允许 PDF、50MB 上限、文件名过滤、路径穿越防护
 */
@RestController
@RequestMapping("/workspace")
@Tag(name = "File Upload API", description = "文件上传接口")
@Slf4j
public class FileUploadController {

    /** 单文件最大 50MB */
    private static final long MAX_FILE_SIZE = 50 * 1024 * 1024;

    /** 文件名非法字符正则：只允许中文、字母、数字、下划线、连字符、点号 */
    private static final Pattern SAFE_FILENAME_PATTERN = Pattern.compile("^[\\u4e00-\\u9fa5a-zA-Z0-9_.\\-]+$");

    private final WorkspaceConfig workspaceConfig;

    public FileUploadController(WorkspaceConfig workspaceConfig) {
        this.workspaceConfig = workspaceConfig;
    }

    @Operation(summary = "上传PDF文件", description = "上传PDF文件到workspace目录，返回服务器完整本地路径")
    @PostMapping("/upload")
    public Map<String, Object> uploadPdf(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "userId", required = false) String userId) {

        Map<String, Object> result = new HashMap<>();

        // 1. 空文件校验
        if (file.isEmpty()) {
            return errorResult("FILE_EMPTY", "文件为空，请选择有效文件");
        }

        // 2. 文件大小校验
        if (file.getSize() > MAX_FILE_SIZE) {
            return errorResult("FILE_TOO_LARGE", "文件超过50MB限制，当前大小: " + formatSize(file.getSize()));
        }

        // 3. 文件名安全校验
        String fileName = file.getOriginalFilename();
        if (fileName == null || fileName.isBlank()) {
            return errorResult("INVALID_FILENAME", "文件名不能为空");
        }

        // 路径穿越防护
        if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            return errorResult("INVALID_FILENAME", "文件名包含非法字符");
        }

        // 文件名特殊字符过滤
        String baseName = getBaseName(fileName);
        if (!SAFE_FILENAME_PATTERN.matcher(baseName).matches()) {
            return errorResult("INVALID_FILENAME", "文件名包含特殊字符，只允许中文、字母、数字、下划线、连字符");
        }

        // 4. 文件类型校验：仅允许 PDF
        if (!fileName.toLowerCase().endsWith(".pdf")) {
            return errorResult("NOT_PDF", "仅支持 PDF 文件上传");
        }

        // 5. 写入 workspace
        try {
            String userWorkspace = workspaceConfig.getUserWorkspacePath(userId, "academic-researcher");
            Path workspace = Paths.get(userWorkspace, "uploads").toAbsolutePath().normalize();
            Files.createDirectories(workspace);

            // 防止文件名冲突：加时间戳前缀
            // 存储文件名强制 ASCII：纯英文名保留原名，含中文/非ASCII字符时用 hashCode 替代
            // 避免 Docker 容器默认 POSIX locale 下中文文件名 InvalidPathException
            String ext = fileName.substring(fileName.lastIndexOf('.'));
            String safeBaseName = baseName.matches("^[a-zA-Z0-9_.\\-]+$")
                    ? baseName
                    : String.valueOf(Math.abs(baseName.hashCode()));
            String safeFileName = System.currentTimeMillis() + "_" + safeBaseName + ext;
            Path dest = workspace.resolve(safeFileName);

            // 二次校验：确保目标路径在 workspace 内（防路径穿越）
            if (!dest.toAbsolutePath().normalize().startsWith(workspace)) {
                return errorResult("PATH_TRAVERSAL", "检测到非法路径访问");
            }

            file.transferTo(dest.toFile());

            log.info("PDF上传成功: userId={}, file={} -> {}", userId, fileName, dest);

            result.put("success", true);
            // 返回 workspace 相对路径（而非服务器绝对路径），防止目录结构泄露
            String relativePath = "uploads/" + safeFileName;
            result.put("filePath", relativePath);
            result.put("fileName", fileName);
            return result;

        } catch (IOException e) {
            log.error("PDF上传IO异常: {}", e.getMessage());
            return errorResult("IO_ERROR", "文件写入失败，请重试");
        }
    }

    // ────────────────────── 辅助方法 ──────────────────────

    private Map<String, Object> errorResult(String code, String message) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", false);
        result.put("errorCode", code);
        result.put("message", message);
        return result;
    }

    private String getBaseName(String fileName) {
        int dotIndex = fileName.lastIndexOf('.');
        return dotIndex > 0 ? fileName.substring(0, dotIndex) : fileName;
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
