package com.ry.ryaiagent.task;

import com.ry.ryaiagent.config.WorkspaceConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 过期会话资源定时清理任务
 * 每天凌晨 2 点执行，清理超过 7 天未更新的废弃会话：
 * - 删除 PGVector 中该 sessionId 的全部向量
 * - 删除 workspace 下该 sessionId 对应的上传 PDF 文件
 *
 * 安全约束：
 * - 只清理过期会话，绝对不清理活跃会话
 * - 只删除 metadata.sessionId 匹配的向量，禁止全表删除
 * - 文件删除前校验路径在 workspace 内
 *
 * 配置开关：app.session.clean.enable=true（本地开发可关闭）
 */
@Component
@ConditionalOnProperty(name = "app.session.clean.enable", havingValue = "true", matchIfMissing = false)
@Slf4j
public class SessionResourceCleanTask {

    /** 会话过期天数：超过此天数未更新视为废弃 */
    private static final int EXPIRE_DAYS = 7;

    private final JdbcTemplate jdbcTemplate;
    private final WorkspaceConfig workspaceConfig;

    public SessionResourceCleanTask(JdbcTemplate jdbcTemplate, WorkspaceConfig workspaceConfig) {
        this.jdbcTemplate = jdbcTemplate;
        this.workspaceConfig = workspaceConfig;
    }

    /**
     * 每天凌晨 2 点执行清理
     */
    @Scheduled(cron = "0 0 2 * * ?")
    public void cleanExpiredSessionResources() {
        log.info("=== Session resource cleanup started ===");

        try {
            // 1. 查询过期会话（updated_at 超过 7 天，未软删除）
            List<Map<String, Object>> expiredSessions = jdbcTemplate.queryForList(
                    "SELECT session_id, user_id, agent_type FROM agent_session "
                            + "WHERE updated_at < CURRENT_TIMESTAMP - INTERVAL '" + EXPIRE_DAYS + " days' "
                            + "AND is_deleted = false"
            );

            if (expiredSessions.isEmpty()) {
                log.info("No expired sessions found. Cleanup finished.");
                return;
            }

            log.info("Found {} expired sessions to clean", expiredSessions.size());

            int totalVectorsDeleted = 0;
            int totalFilesDeleted = 0;
            int sessionsProcessed = 0;

            for (Map<String, Object> session : expiredSessions) {
                String sessionId = (String) session.get("session_id");
                String userId = (String) session.get("user_id");
                if (userId == null || userId.isBlank()) {
                    userId = WorkspaceConfig.DEFAULT_USER_ID;
                }

                try {
                    int[] result = cleanSingleSession(sessionId, userId);
                    totalVectorsDeleted += result[0];
                    totalFilesDeleted += result[1];
                    sessionsProcessed++;
                } catch (Exception e) {
                    log.error("Failed to clean session {}: {}", sessionId, e.getMessage());
                }
            }

            log.info("=== Session resource cleanup completed === "
                            + "sessions={}, vectorsDeleted={}, filesDeleted={}",
                    sessionsProcessed, totalVectorsDeleted, totalFilesDeleted);

        } catch (Exception e) {
            log.error("Session resource cleanup failed: {}", e.getMessage(), e);
        }
    }

    /**
     * 清理单个会话的向量数据和磁盘文件
     *
     * @return int[2]: [0]=删除向量数, [1]=删除文件数
     */
    private int[] cleanSingleSession(String sessionId, String userId) {
        int vectorsDeleted = 0;
        int filesDeleted = 0;

        // 1. 查询该 session 的向量文件路径
        Set<String> filePathsToDelete = new HashSet<>();
        try {
            // 优先使用 filePath 元数据
            List<String> filePaths = jdbcTemplate.queryForList(
                    "SELECT DISTINCT metadata->>'filePath' FROM academic_vectors "
                            + "WHERE metadata->>'sessionId' = ? AND metadata->>'filePath' IS NOT NULL "
                            + "AND metadata->>'filePath' != ''",
                    String.class, sessionId
            );
            filePathsToDelete.addAll(filePaths);

            // 兜底：使用 sourceName 匹配
            if (filePathsToDelete.isEmpty()) {
                List<String> sourceNames = jdbcTemplate.queryForList(
                        "SELECT DISTINCT metadata->>'sourceName' FROM academic_vectors "
                                + "WHERE metadata->>'sessionId' = ?",
                        String.class, sessionId
                );
                if (!sourceNames.isEmpty()) {
                    findFilesBySourceNames(sourceNames, userId, filePathsToDelete);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to query file paths for session {}: {}", sessionId, e.getMessage());
        }

        // 2. 删除向量记录
        try {
            vectorsDeleted = jdbcTemplate.update(
                    "DELETE FROM academic_vectors WHERE metadata->>'sessionId' = ?",
                    sessionId
            );
        } catch (Exception e) {
            log.error("Failed to delete vectors for session {}: {}", sessionId, e.getMessage());
        }

        // 3. 删除磁盘文件
        for (String filePath : filePathsToDelete) {
            try {
                Path path = Paths.get(filePath).toAbsolutePath().normalize();
                String basePath = Paths.get(workspaceConfig.getBasePath()).toAbsolutePath().normalize().toString();
                if (!path.toString().startsWith(basePath)) {
                    log.warn("Skipping file outside workspace: {}", filePath);
                    continue;
                }
                if (Files.exists(path)) {
                    Files.delete(path);
                    filesDeleted++;
                }
            } catch (Exception e) {
                log.warn("Failed to delete file {}: {}", filePath, e.getMessage());
            }
        }

        if (vectorsDeleted > 0 || filesDeleted > 0) {
            log.info("Cleaned session {}: vectors={}, files={}", sessionId, vectorsDeleted, filesDeleted);
        }

        return new int[]{vectorsDeleted, filesDeleted};
    }

    /**
     * 根据 sourceName 列表在用户 uploads 目录中查找匹配的文件
     */
    private void findFilesBySourceNames(List<String> sourceNames, String userId, Set<String> filePathsToDelete) {
        try {
            String uploadsDir = Paths.get(
                    workspaceConfig.getUserWorkspacePath(userId, "academic-researcher"),
                    "uploads"
            ).toAbsolutePath().normalize().toString();

            Path uploadsPath = Paths.get(uploadsDir);
            if (!Files.isDirectory(uploadsPath)) return;

            try (var stream = Files.list(uploadsPath)) {
                stream.filter(Files::isRegularFile)
                        .filter(p -> p.toString().toLowerCase().endsWith(".pdf"))
                        .forEach(p -> {
                            String name = p.getFileName().toString();
                            for (String sn : sourceNames) {
                                if (name.endsWith("_" + sn) || name.equals(sn)) {
                                    filePathsToDelete.add(p.toAbsolutePath().normalize().toString());
                                    break;
                                }
                            }
                        });
            }
        } catch (Exception e) {
            log.warn("Failed to find files by sourceNames for userId={}: {}", userId, e.getMessage());
        }
    }
}
