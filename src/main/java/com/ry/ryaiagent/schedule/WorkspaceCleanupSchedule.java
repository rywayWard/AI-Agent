package com.ry.ryaiagent.schedule;

import com.ry.ryaiagent.config.WorkspaceConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Workspace 定时清理任务
 * 每天凌晨 3:00 执行，删除超过配置保留天数的临时文件、报告、沙箱产物
 * 保留目录结构，只删过期文件
 *
 * 清理范围：
 * - {base-path}/{userId}/code-craftsman/.sandbox/  — 代码沙箱临时文件
 * - {base-path}/{userId}/academic-researcher/reports/ — 学术报告（超过保留期）
 * - {base-path}/{userId}/code-craftsman/ 下直接文件（非 .sandbox 子目录中的临时文件）
 *
 * 不清理：
 * - papers/ 目录（用户上传的原始论文）
 * - 源代码文件（用户主动写入的）
 */
@Component
@Slf4j
public class WorkspaceCleanupSchedule {

    private final WorkspaceConfig workspaceConfig;

    public WorkspaceCleanupSchedule(WorkspaceConfig workspaceConfig) {
        this.workspaceConfig = workspaceConfig;
    }

    /**
     * 每天凌晨 3:00 执行清理
     * 可通过 app.workspace.enable-scheduled-clean=false 关闭
     */
    @Scheduled(cron = "0 0 3 * * ?")
    public void cleanupExpiredFiles() {
        if (!workspaceConfig.isEnableScheduledClean()) {
            log.debug("Scheduled cleanup is disabled, skipping");
            return;
        }

        log.info("Starting workspace cleanup, retentionDays={}, basePath={}",
                workspaceConfig.getFileRetentionDays(), workspaceConfig.getBasePath());

        Path basePath = Paths.get(workspaceConfig.getBasePath()).toAbsolutePath().normalize();
        if (!Files.exists(basePath)) {
            log.info("Workspace base path does not exist, skipping cleanup");
            return;
        }

        int retentionDays = workspaceConfig.getFileRetentionDays();
        Instant cutoff = Instant.now().minusSeconds((long) retentionDays * 24 * 60 * 60);
        AtomicInteger deletedCount = new AtomicInteger(0);
        AtomicInteger deletedSize = new AtomicInteger(0);

        try {
            // 遍历所有用户目录
            Files.walkFileTree(basePath, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    String dirName = dir.getFileName().toString();
                    // 只清理 sandbox 和 reports 目录
                    if (dirName.equals(".sandbox") || dirName.equals("reports")) {
                        cleanDirectory(dir, cutoff, deletedCount, deletedSize);
                        return FileVisitResult.SKIP_SUBTREE; // 已在 cleanDirectory 中递归
                    }
                    return FileVisitResult.CONTINUE;
                }
            });

            log.info("Workspace cleanup completed: deleted {} files, freed {} bytes",
                    deletedCount.get(), deletedSize.get());

        } catch (IOException e) {
            log.error("Workspace cleanup failed: {}", e.getMessage());
        }
    }

    /**
     * 清理指定目录下超过保留期的文件（保留目录结构）
     */
    private void cleanDirectory(Path dir, Instant cutoff, AtomicInteger deletedCount, AtomicInteger deletedSize) {
        if (!Files.exists(dir) || !Files.isDirectory(dir)) {
            return;
        }

        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    try {
                        Instant lastModified = attrs.lastModifiedTime().toInstant();
                        if (lastModified.isBefore(cutoff)) {
                            long size = attrs.size();
                            Files.deleteIfExists(file);
                            deletedCount.incrementAndGet();
                            deletedSize.addAndGet((int) Math.min(size, Integer.MAX_VALUE));
                            log.debug("Deleted expired file: {} (lastModified={})",
                                    file, LocalDateTime.ofInstant(lastModified, ZoneId.systemDefault()));
                        }
                    } catch (IOException e) {
                        log.warn("Failed to delete file {}: {}", file, e.getMessage());
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path d, IOException exc) {
                    // 不删除目录本身（保留目录结构），但删除空子目录
                    if (exc == null && !d.equals(dir)) {
                        try {
                            // 如果子目录为空，删除
                            if (Files.list(d).findAny().isEmpty()) {
                                Files.deleteIfExists(d);
                            }
                        } catch (IOException e) {
                            // 忽略
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            log.warn("Failed to clean directory {}: {}", dir, e.getMessage());
        }
    }
}
