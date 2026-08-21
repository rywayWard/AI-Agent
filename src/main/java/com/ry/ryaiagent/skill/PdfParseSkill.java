package com.ry.ryaiagent.skill;

import com.ry.ryaiagent.config.WorkspaceConfig;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * PDF 文本解析 Skill
 * 使用 Apache PDFBox 提取 PDF 纯文本，做基础清洗（多余换行、空白字符）。
 * 以 @Component 注册为 Spring Bean，通过 Spring AI @Tool 注解暴露给 Agent。
 * 仅允许读取项目 Workspace 目录内的 PDF 文件，禁止读取系统其他路径。
 */
@Component
@Slf4j
public class PdfParseSkill {

    private final WorkspaceConfig workspaceConfig;

    public PdfParseSkill(WorkspaceConfig workspaceConfig) {
        this.workspaceConfig = workspaceConfig;
    }

    @Tool(description = "Extract plain text from a PDF file in the workspace. "
            + "Uses PDFBox to read all pages and returns cleaned text (extra whitespace/newlines removed). "
            + "Only allows reading PDF files within the configured workspace directory.")
    public String parsePdfText(
            @ToolParam(description = "Absolute or relative path of the PDF file within the workspace. "
                    + "Examples: 'D:/workspace/default/academic-researcher/papers/test.pdf' or 'papers/test.pdf' (relative to user's academic-researcher directory)")
            String filePath
    ) {
        log.info("PdfParseSkill: parsing PDF path={}", filePath);

        // 1. 基本校验
        if (filePath == null || filePath.isBlank()) {
            return "Error: File path cannot be empty.";
        }
        String trimmed = filePath.trim();

        // 禁止路径穿越
        if (trimmed.contains("..")) {
            return "Error: Path traversal ('..') is not allowed in file path.";
        }

        // 必须是 PDF
        if (!trimmed.toLowerCase().endsWith(".pdf")) {
            return "Error: Only PDF files are supported. The path must end with '.pdf'.";
        }

        // 2. 解析路径 + 安全校验
        File pdfFile;
        try {
            Path resolved;
            if (Paths.get(trimmed).isAbsolute()) {
                // 绝对路径：校验是否在 workspace 内
                resolved = Paths.get(trimmed).toAbsolutePath().normalize();
                String securityError = validateInWorkspace(resolved);
                if (securityError != null) {
                    return securityError;
                }
            } else {
                // 相对路径：基于 default 用户的 academic-researcher 目录解析
                String baseDir = workspaceConfig.getUserWorkspacePath(WorkspaceConfig.DEFAULT_USER_ID, "academic-researcher");
                resolved = Paths.get(baseDir, trimmed).toAbsolutePath().normalize();
                // 校验解析后仍在 workspace 内
                String securityError = validateInWorkspace(resolved);
                if (securityError != null) {
                    return securityError;
                }
            }

            pdfFile = resolved.toFile();
        } catch (Exception e) {
            return "Error: Invalid file path: " + e.getMessage();
        }

        // 3. 文件存在性校验
        if (!pdfFile.exists()) {
            return "Error: File not found: " + pdfFile.getAbsolutePath();
        }
        if (!pdfFile.isFile()) {
            return "Error: Path is not a regular file: " + pdfFile.getAbsolutePath();
        }
        // 文件大小校验（限制 50MB）
        if (pdfFile.length() > 50 * 1024 * 1024) {
            return "Error: File too large (over 50MB). This tool supports PDF files up to 50MB.";
        }

        // 4. PDFBox 解析
        try (PDDocument document = Loader.loadPDF(pdfFile)) {
            int pageCount = document.getNumberOfPages();
            log.info("PdfParseSkill: PDF loaded, {} pages, file={}", pageCount, pdfFile.getName());

            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String rawText = stripper.getText(document);

            // 5. 文本清洗
            String cleanedText = cleanText(rawText);

            // 6. 截断保护（超过 50000 字符截断）
            if (cleanedText.length() > 50000) {
                cleanedText = cleanedText.substring(0, 50000)
                        + "\n\n... [Truncated: total " + cleanedText.length() + " chars, showing first 50000]";
            }

            // 构建结果
            StringBuilder result = new StringBuilder();
            result.append("PDF parsed successfully.\n");
            result.append("File: ").append(pdfFile.getName()).append("\n");
            result.append("Pages: ").append(pageCount).append("\n");
            result.append("Characters: ").append(cleanedText.length()).append("\n");
            result.append("---\n");
            result.append(cleanedText);

            return result.toString();

        } catch (java.io.IOException e) {
            if (e.getMessage() != null && e.getMessage().contains("encrypted")) {
                return "Error: This PDF is encrypted/password-protected and cannot be parsed.";
            }
            log.error("PdfParseSkill: failed to parse PDF {}: {}", pdfFile.getName(), e.getMessage());
            return "Error: Failed to parse PDF file: " + e.getMessage();
        } catch (Exception e) {
            log.error("PdfParseSkill: unexpected error parsing PDF {}: {}", pdfFile.getName(), e.getMessage());
            return "Error: Unexpected error while parsing PDF: " + e.getMessage();
        }
    }

    /**
     * 校验路径是否在 workspace 基目录内
     * 防止读取系统其他路径的文件
     */
    private String validateInWorkspace(Path resolvedPath) {
        String basePath = Paths.get(workspaceConfig.getBasePath()).toAbsolutePath().normalize().toString();
        String normalized = resolvedPath.toString();

        if (!normalized.startsWith(basePath)) {
            log.warn("PdfParseSkill security: path outside workspace blocked. target={}, workspaceBase={}",
                    normalized, basePath);
            return "Error: Access denied. File path must be within the workspace directory ("
                    + basePath + "). Target: " + normalized;
        }
        return null;
    }

    /**
     * 基础文本清洗
     * 1. 合并连续空行为单个换行
     * 2. 去除行首行尾多余空白
     * 3. 合并行内连续多个空格为单个
     * 4. 去除控制字符（保留换行和制表符）
     */
    private String cleanText(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }

        // 去除控制字符（保留 \n \t）
        StringBuilder sb = new StringBuilder(raw.length());
        for (char c : raw.toCharArray()) {
            if (c == '\n' || c == '\t' || c == '\r' || c >= ' ') {
                sb.append(c);
            }
        }
        String text = sb.toString();

        // 统一换行符
        text = text.replace("\r\n", "\n").replace("\r", "\n");

        // 合并连续空行（3个以上换行 → 2个换行 = 一个空行）
        text = text.replaceAll("\n{3,}", "\n\n");

        // 去除每行首尾空白
        String[] lines = text.split("\n");
        StringBuilder cleaned = new StringBuilder(text.length());
        for (String line : lines) {
            String trimmedLine = line.trim();
            // 合并行内连续空格
            trimmedLine = trimmedLine.replaceAll(" {2,}", " ");
            cleaned.append(trimmedLine).append("\n");
        }

        // 去除首尾空白
        return cleaned.toString().trim();
    }
}
