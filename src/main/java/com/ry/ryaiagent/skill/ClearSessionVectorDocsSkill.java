package com.ry.ryaiagent.skill;

import com.ry.ryaiagent.config.WorkspaceConfig;
import com.ry.ryaiagent.rag.AcademicKnowledgeBase;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 会话向量文档清理 Skill
 * 清除指定 sessionId 的 PGVector 向量数据和对应的上传 PDF 文件。
 * 安全约束：只允许删除传入 sessionId 对应的数据，严禁全表删除。
 *
 * 使用场景：用户说「清空文档」「清除上传 pdf」「移除全部上传文件」时触发。
 */
@Component
@Slf4j
public class ClearSessionVectorDocsSkill {

    private final JdbcTemplate jdbcTemplate;
    private final WorkspaceConfig workspaceConfig;
    private final AcademicKnowledgeBase academicKnowledgeBase;

    public ClearSessionVectorDocsSkill(JdbcTemplate jdbcTemplate,
                                       WorkspaceConfig workspaceConfig,
                                       AcademicKnowledgeBase academicKnowledgeBase) {
        this.jdbcTemplate = jdbcTemplate;
        this.workspaceConfig = workspaceConfig;
        this.academicKnowledgeBase = academicKnowledgeBase;
    }

    @Tool(description = "Clear all vector data and uploaded PDF files for a specific session. "
            + "Deletes PGVector records and disk files associated with the given sessionId. "
            + "Only affects the specified session — other sessions are NOT impacted. "
            + "Trigger this when user says 'clear documents', 'remove uploaded PDFs', or 'clean up files'.")
    public String clearSessionVectorDocs(
            @ToolParam(description = "The session ID whose vector data and PDF files should be cleared. Must be non-empty.")
            String sessionId
    ) {
        log.info("ClearSessionVectorDocsSkill: clearing session={}", sessionId);

        // 1. 安全校验：sessionId 不能为空
        if (sessionId == null || sessionId.isBlank()) {
            return "Error: sessionId cannot be empty. Aborting to prevent accidental full-table deletion.";
        }
        String trimmedSessionId = sessionId.trim();

        // 2. 查询该 session 的向量文件路径（精确删除磁盘文件）
        Set<String> filePathsToDelete = new HashSet<>();
        try {
            // 优先使用 filePath 元数据（新上传的文档带有此字段）
            List<String> filePaths = jdbcTemplate.queryForList(
                    "SELECT DISTINCT metadata->>'filePath' FROM academic_vectors "
                            + "WHERE metadata->>'sessionId' = ? AND metadata->>'filePath' IS NOT NULL "
                            + "AND metadata->>'filePath' != ''",
                    String.class, trimmedSessionId
            );
            filePathsToDelete.addAll(filePaths);

            // 兜底：对于没有 filePath 元数据的历史文档，使用 sourceName 匹配
            if (filePathsToDelete.isEmpty()) {
                List<String> sourceNames = jdbcTemplate.queryForList(
                        "SELECT DISTINCT metadata->>'sourceName' FROM academic_vectors "
                                + "WHERE metadata->>'sessionId' = ?",
                        String.class, trimmedSessionId
                );
                if (!sourceNames.isEmpty()) {
                    // 查询 userId 以定位用户目录
                    String userId = resolveUserId(trimmedSessionId);
                    String uploadsDir = Paths.get(
                            workspaceConfig.getUserWorkspacePath(userId, "academic-researcher"),
                            "uploads"
                    ).toAbsolutePath().normalize().toString();

                    Path uploadsPath = Paths.get(uploadsDir);
                    if (Files.isDirectory(uploadsPath)) {
                        try (var stream = Files.list(uploadsPath)) {
                            stream.filter(Files::isRegularFile)
                                    .filter(p -> p.toString().toLowerCase().endsWith(".pdf"))
                                    .forEach(p -> {
                                        String name = p.getFileName().toString();
                                        // 去掉时间戳前缀匹配 sourceName（格式：timestamp_originalName.pdf）
                                        for (String sn : sourceNames) {
                                            if (name.endsWith("_" + sn) || name.equals(sn)) {
                                                filePathsToDelete.add(p.toAbsolutePath().normalize().toString());
                                                break;
                                            }
                                        }
                                    });
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to query file paths for session {}: {}", trimmedSessionId, e.getMessage());
        }

        // 3. 删除 PGVector 向量记录
        int deletedVectors = 0;
        try {
            deletedVectors = jdbcTemplate.update(
                    "DELETE FROM academic_vectors WHERE metadata->>'sessionId' = ?",
                    trimmedSessionId
            );
            log.info("Deleted {} vector records for sessionId={}", deletedVectors, trimmedSessionId);
        } catch (Exception e) {
            log.error("Failed to delete vectors for session {}: {}", trimmedSessionId, e.getMessage());
            return "Error: Failed to delete vector records: " + e.getMessage();
        }

        // 4. 删除磁盘文件（逐个删除，跳过不存在的）
        int deletedFiles = 0;
        for (String filePath : filePathsToDelete) {
            try {
                Path path = Paths.get(filePath).toAbsolutePath().normalize();
                // 安全校验：文件必须在 workspace 内
                String basePath = Paths.get(workspaceConfig.getBasePath()).toAbsolutePath().normalize().toString();
                if (!path.toString().startsWith(basePath)) {
                    log.warn("Skipping file outside workspace: {}", filePath);
                    continue;
                }
                if (Files.exists(path)) {
                    Files.delete(path);
                    deletedFiles++;
                    log.info("Deleted file: {}", path);
                } else {
                    log.debug("File already gone: {}", path);
                }
            } catch (Exception e) {
                log.warn("Failed to delete file {}: {}", filePath, e.getMessage());
            }
        }

        // 5. 构建结果
        String result = String.format(
                "Session resources cleared successfully.\n"
                        + "Session: %s\n"
                        + "Deleted vector records: %d\n"
                        + "Deleted disk files: %d\n"
                        + "The knowledge base for this session is now empty. "
                        + "You can upload new documents to rebuild it.",
                trimmedSessionId, deletedVectors, deletedFiles
        );
        log.info("ClearSessionVectorDocsSkill completed: {}", result.replace("\n", " | "));
        return result;
    }

    /**
     * 从 sessionId 解析 userId
     * 查 agent_session 表，查不到 fallback 为 "default"
     */
    private String resolveUserId(String sessionId) {
        try {
            List<String> results = jdbcTemplate.queryForList(
                    "SELECT user_id FROM agent_session WHERE session_id = ? AND is_deleted = false",
                    String.class, sessionId
            );
            String userId = results.isEmpty() ? null : results.get(0);
            return (userId != null && !userId.isBlank()) ? userId : WorkspaceConfig.DEFAULT_USER_ID;
        } catch (Exception e) {
            log.warn("Failed to resolve userId for session {}: {}", sessionId, e.getMessage());
            return WorkspaceConfig.DEFAULT_USER_ID;
        }
    }
}
