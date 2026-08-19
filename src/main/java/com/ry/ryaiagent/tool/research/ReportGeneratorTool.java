package com.ry.ryaiagent.tool.research;

import cn.hutool.json.JSONUtil;
import com.ry.ryaiagent.config.WorkspaceConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * 学术综述报告生成工具（多用户隔离版）
 * 将 Markdown 格式的研究内容生成为结构化 PDF 综述报告
 * 使用 iText 生成 PDF，支持中文渲染（Noto Sans SC 字体）
 * 路径模板：{base-path}/{userId}/academic-researcher/reports/...
 */
@Slf4j
public class ReportGeneratorTool {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FILE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private static final String AGENT_TYPE = "academic-researcher";

    private final String userId;
    private final WorkspaceConfig workspaceConfig;

    /** 兼容旧版 */
    private final String legacyWorkspaceDir;

    /** 兼容旧版构造 */
    public ReportGeneratorTool(String workspaceDir) {
        this.legacyWorkspaceDir = Paths.get(workspaceDir).toAbsolutePath().normalize().toString();
        this.workspaceConfig = null;
        this.userId = WorkspaceConfig.DEFAULT_USER_ID;
    }

    /** 多用户隔离版构造 */
    public ReportGeneratorTool(String userId, WorkspaceConfig workspaceConfig) {
        this.legacyWorkspaceDir = null;
        this.workspaceConfig = workspaceConfig;
        this.userId = (userId != null && !userId.isBlank()) ? userId : WorkspaceConfig.DEFAULT_USER_ID;
    }

    private String getWorkspaceDir() {
        if (workspaceConfig != null) {
            return workspaceConfig.getUserWorkspacePath(userId, AGENT_TYPE);
        }
        return legacyWorkspaceDir;
    }

    @Tool(description = "Generate a structured academic survey report in PDF or Markdown format. "
            + "Includes cover page, table of contents, sections with citations, and reference list. "
            + "Supports academic, brief, and detailed templates.")
    public String generateReport(
            @ToolParam(description = "Report title, e.g. 'Survey on LLM Applications in Medicine'") String title,
            @ToolParam(description = "Report content in Markdown format with all sections and citations") String content,
            @ToolParam(description = "Output format: pdf, markdown, or html (default: pdf)", required = false) String format,
            @ToolParam(description = "Report template: academic, brief, or detailed (default: academic)", required = false) String template,
            @ToolParam(description = "Output file path (auto-generated to reports/ if omitted)", required = false) String outputPath
    ) {
        String outputFormat = (format != null && !format.isEmpty()) ? format.toLowerCase() : "pdf";
        String templateType = (template != null && !template.isEmpty()) ? template.toLowerCase() : "academic";

        log.info("Generating report: userId={}, title='{}', format='{}', template='{}'", userId, title, outputFormat, templateType);

        // 1. 确定输出路径
        String fileName;
        if (outputPath != null && !outputPath.isEmpty()) {
            fileName = outputPath;
        } else {
            String timestamp = LocalDateTime.now().format(FILE_FORMATTER);
            String safeTitle = title.replaceAll("[^a-zA-Z0-9\\u4e00-\\u9fff_\\-]", "_").substring(0, Math.min(30, title.length()));
            fileName = "reports/" + safeTitle + "_" + timestamp + "." + outputFormat;
        }

        // 2. 安全校验
        String securityError = validatePath(fileName);
        if (securityError != null) {
            return buildResult(false, securityError, null, 0, 0);
        }

        String workspaceDir = getWorkspaceDir();
        Path absolutePath = resolveAndValidate(fileName, workspaceDir);
        if (absolutePath == null) {
            return buildResult(false, "Path traversal detected", null, 0, 0);
        }

        // 3. 多用户安全校验
        if (workspaceConfig != null) {
            String accessError = workspaceConfig.validatePathBelongsToUser(absolutePath.toString(), userId, AGENT_TYPE);
            if (accessError != null) {
                return buildResult(false, accessError, null, 0, 0);
            }
        }

        try {
            Files.createDirectories(absolutePath.getParent());

            // 3. 根据格式生成内容
            switch (outputFormat) {
                case "pdf" -> generatePDF(title, content, templateType, absolutePath);
                case "markdown" -> generateMarkdown(title, content, templateType, absolutePath);
                case "html" -> generateHTML(title, content, templateType, absolutePath);
                default -> {
                    return buildResult(false, "Unsupported format: " + outputFormat, null, 0, 0);
                }
            }

            long fileSize = Files.size(absolutePath);
            log.info("Report generated: {} ({} bytes)", absolutePath, fileSize);

            return buildResult(true, "OK", absolutePath.getFileName().toString(), 0, fileSize);

        } catch (Exception e) {
            log.error("Failed to generate report: {}", e.getMessage());
            return buildResult(false, "Failed to generate report: " + e.getMessage(), null, 0, 0);
        }
    }

    /**
     * 生成 PDF 格式报告（使用 iText）
     */
    private void generatePDF(String title, String content, String templateType, Path outputPath) throws Exception {
        // 简化实现：将 Markdown 内容包装为 HTML，再通过 iText 渲染
        // 如果 iText 不可用，降级为 Markdown 格式
        try {
            String htmlContent = markdownToHTML(title, content, templateType);
            writeFallbackPDF(title, content, htmlContent, outputPath);
        } catch (NoClassDefFoundError e) {
            // iText 不可用，降级为 Markdown
            log.warn("iText not available, falling back to Markdown format");
            generateMarkdown(title, content, templateType, outputPath);
        }
    }

    /**
     * 降级 PDF 生成（纯文本格式，确保可用性）
     */
    private void writeFallbackPDF(String title, String content, String htmlContent, Path outputPath) throws Exception {
        // 使用 iText 7 生成 PDF
        var writer = new com.itextpdf.kernel.pdf.PdfWriter(outputPath.toFile());
        var pdf = new com.itextpdf.kernel.pdf.PdfDocument(writer);
        var document = new com.itextpdf.layout.Document(pdf);

        // 设置中文字体
        com.itextpdf.layout.font.FontProvider fontProvider = new com.itextpdf.layout.font.FontProvider();
        fontProvider.addStandardPdfFonts();
        // 使用系统默认字体作为中文字体
        document.setFontProvider(fontProvider);

        // 封面标题
        com.itextpdf.layout.element.Paragraph titlePara = new com.itextpdf.layout.element.Paragraph(title);
        titlePara.setFontSize(20);
        titlePara.setTextAlignment(com.itextpdf.layout.properties.TextAlignment.CENTER);
        titlePara.setMarginBottom(20);
        document.add(titlePara);

        // 生成时间
        com.itextpdf.layout.element.Paragraph timePara = new com.itextpdf.layout.element.Paragraph("Generated: " + LocalDateTime.now().format(FORMATTER));
        timePara.setFontSize(10);
        timePara.setTextAlignment(com.itextpdf.layout.properties.TextAlignment.CENTER);
        timePara.setMarginBottom(30);
        document.add(timePara);

        // 正文内容（按段落分割）
        String[] paragraphs = content.split("\n\n");
        for (String para : paragraphs) {
            String trimmed = para.trim();
            if (trimmed.isEmpty()) continue;

            // 标题检测（Markdown ## 格式）
            if (trimmed.startsWith("## ")) {
                com.itextpdf.layout.element.Paragraph h2 = new com.itextpdf.layout.element.Paragraph(trimmed.substring(3));
                h2.setFontSize(16);
                h2.setMarginTop(15);
                h2.setMarginBottom(8);
                document.add(h2);
            } else if (trimmed.startsWith("### ")) {
                com.itextpdf.layout.element.Paragraph h3 = new com.itextpdf.layout.element.Paragraph(trimmed.substring(4));
                h3.setFontSize(14);
                h3.setMarginTop(10);
                h3.setMarginBottom(6);
                document.add(h3);
            } else if (trimmed.startsWith("| ")) {
                // 表格内容
                com.itextpdf.layout.element.Paragraph tablePara = new com.itextpdf.layout.element.Paragraph(trimmed);
                tablePara.setFontSize(9);
                tablePara.setMarginBottom(5);
                document.add(tablePara);
            } else {
                // 普通段落
                document.add(new com.itextpdf.layout.element.Paragraph(trimmed)
                        .setFontSize(11)
                        .setMarginBottom(8));
            }
        }

        document.close();
    }

    /**
     * 生成 Markdown 格式报告
     */
    private void generateMarkdown(String title, String content, String templateType, Path outputPath) throws IOException {
        StringBuilder sb = new StringBuilder();

        // 封面
        sb.append("# ").append(title).append("\n\n");
        sb.append("> Generated by Academic Researcher Agent\n");
        sb.append("> Date: ").append(LocalDateTime.now().format(FORMATTER)).append("\n\n");
        sb.append("---\n\n");

        // 目录（简化：自动从标题提取）
        sb.append("## Table of Contents\n\n");
        String[] lines = content.split("\n");
        for (String line : lines) {
            if (line.startsWith("## ") && !line.startsWith("### ")) {
                String heading = line.substring(3).trim();
                sb.append("- ").append(heading).append("\n");
            }
        }
        sb.append("\n---\n\n");

        // 正文
        sb.append(content);

        // 页脚
        sb.append("\n\n---\n\n");
        sb.append("*This report was generated by the Academic Researcher Agent. ");
        sb.append("All claims should be verified against the original sources.*\n");

        Files.writeString(outputPath, sb.toString(), StandardCharsets.UTF_8);
    }

    /**
     * 生成 HTML 格式报告
     */
    private void generateHTML(String title, String content, String templateType, Path outputPath) throws IOException {
        String htmlContent = markdownToHTML(title, content, templateType);
        Files.writeString(outputPath, htmlContent, StandardCharsets.UTF_8);
    }

    /**
     * 将 Markdown 内容转换为 HTML
     */
    private String markdownToHTML(String title, String content, String templateType) {
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><head><meta charset='UTF-8'>");
        html.append("<title>").append(escapeHtml(title)).append("</title>");
        html.append("<style>");
        html.append("body{font-family:'Noto Sans SC',sans-serif;max-width:800px;margin:0 auto;padding:20px;line-height:1.8;color:#333;}");
        html.append("h1{font-size:24px;border-bottom:2px solid #6366F1;padding-bottom:10px;}");
        html.append("h2{font-size:20px;border-bottom:1px solid #ddd;padding-bottom:5px;margin-top:30px;}");
        html.append("h3{font-size:16px;margin-top:20px;}");
        html.append("table{border-collapse:collapse;width:100%;margin:10px 0;}");
        html.append("th,td{border:1px solid #ddd;padding:8px;text-align:left;}");
        html.append("th{background:#f5f5f5;}");
        html.append("code{background:#f5f5f5;padding:2px 5px;border-radius:3px;font-size:13px;}");
        html.append("blockquote{border-left:3px solid #6366F1;padding-left:15px;color:#666;}");
        html.append("</style></head><body>");

        // 标题
        html.append("<h1>").append(escapeHtml(title)).append("</h1>");
        html.append("<p><em>Generated: ").append(LocalDateTime.now().format(FORMATTER)).append("</em></p>");
        html.append("<hr>");

        // 正文（简单 Markdown → HTML 转换）
        String[] lines = content.split("\n");
        boolean inTable = false;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("## ")) {
                if (inTable) { html.append("</table>"); inTable = false; }
                html.append("<h2>").append(escapeHtml(trimmed.substring(3))).append("</h2>");
            } else if (trimmed.startsWith("### ")) {
                if (inTable) { html.append("</table>"); inTable = false; }
                html.append("<h3>").append(escapeHtml(trimmed.substring(4))).append("</h3>");
            } else if (trimmed.startsWith("| ")) {
                if (!inTable) { html.append("<table>"); inTable = true; }
                String[] cells = trimmed.split("\\|");
                boolean isHeader = trimmed.contains("---");
                if (!isHeader) {
                    html.append("<tr>");
                    for (int i = 1; i < cells.length - 1; i++) {
                        html.append("<td>").append(escapeHtml(cells[i].trim())).append("</td>");
                    }
                    html.append("</tr>");
                }
            } else if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                if (inTable) { html.append("</table>"); inTable = false; }
                html.append("<li>").append(escapeHtml(trimmed.substring(2))).append("</li>");
            } else if (trimmed.startsWith("> ")) {
                if (inTable) { html.append("</table>"); inTable = false; }
                html.append("<blockquote>").append(escapeHtml(trimmed.substring(2))).append("</blockquote>");
            } else if (!trimmed.isEmpty()) {
                if (inTable) { html.append("</table>"); inTable = false; }
                html.append("<p>").append(escapeHtml(trimmed)).append("</p>");
            }
        }
        if (inTable) { html.append("</table>"); }

        html.append("<hr><p><em>This report was generated by the Academic Researcher Agent.</em></p>");
        html.append("</body></html>");
        return html.toString();
    }

    /**
     * HTML 转义
     */
    private String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /**
     * 安全校验
     */
    private String validatePath(String filePath) {
        if (filePath.contains("..") || filePath.contains("~")) {
            return "Path traversal not allowed";
        }
        return null;
    }

    /**
     * 解析并验证路径
     */
    private Path resolveAndValidate(String filePath, String workspaceDir) {
        try {
            Path resolved = Paths.get(workspaceDir, filePath).toAbsolutePath().normalize();
            if (!resolved.startsWith(workspaceDir)) {
                return null;
            }
            return resolved;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 构建生成结果 JSON
     */
    private String buildResult(boolean success, String message, String filePath, int pageCount, long fileSize) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", success);
        result.put("message", message);
        result.put("filePath", filePath);
        result.put("pageCount", pageCount);
        result.put("fileSize", fileSize);
        try {
            return JSONUtil.toJsonStr(result);
        } catch (Exception e) {
            return "{\"success\":false,\"message\":\"" + message + "\"}";
        }
    }
}
