package com.ry.ryaiagent.tool.research;

import cn.hutool.json.JSONUtil;
import com.ry.ryaiagent.config.WorkspaceConfig;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PDF 论文解析工具（多用户隔离版）
 * 使用 Apache PDFBox 提取结构化内容：标题、作者、摘要、章节、表格、参考文献
 * 仅允许读取当前用户学术工作目录下的 PDF 文件
 * 路径模板：{base-path}/{userId}/academic-researcher/papers/...
 */
@Slf4j
public class PDFParseTool {

    private static final String AGENT_TYPE = "academic-researcher";

    private final String userId;
    private final WorkspaceConfig workspaceConfig;

    /** 兼容旧版 */
    private final String legacyWorkspaceDir;

    /** 章节标题正则（匹配常见学术论文章节标题） */
    private static final Pattern SECTION_PATTERN = Pattern.compile(
            "^\\s*(\\d+(?:\\.\\d+)*)\\s+([A-Z][A-Za-z\\s:,\\-]+)$|" +
            "^\\s*(Abstract|Introduction|Background|Related Work|Method(?:ology)?|Results?|Discussion|Conclusion|References|Acknowledgements?|Appendix)\\s*$",
            Pattern.MULTILINE | Pattern.CASE_INSENSITIVE
    );

    /** 参考文献行正则 */
    private static final Pattern REF_PATTERN = Pattern.compile(
            "^\\s*\\[(\\d+)]\\s+(.+)$|" +
            "^\\s*(\\d+)\\.\\s+(.+)$",
            Pattern.MULTILINE
    );

    /** 兼容旧版构造 */
    public PDFParseTool(String workspaceDir) {
        this.legacyWorkspaceDir = Paths.get(workspaceDir).toAbsolutePath().normalize().toString();
        this.workspaceConfig = null;
        this.userId = WorkspaceConfig.DEFAULT_USER_ID;
    }

    /** 多用户隔离版构造 */
    public PDFParseTool(String userId, WorkspaceConfig workspaceConfig) {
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

    @Tool(description = "Parse a PDF academic paper and extract structured content. "
            + "Extracts title, authors, abstract, sections, tables, references. "
            + "Supports single-column and double-column layouts. "
            + "PDF file must be in the academic workspace directory.")
    public String parsePDF(
            @ToolParam(description = "PDF file path relative to the academic workspace, e.g. papers/attention-is-all-you-need.pdf") String filePath,
            @ToolParam(description = "Whether to extract image info (slower, default false)", required = false) Boolean extractImages,
            @ToolParam(description = "Whether to extract table data (default true)", required = false) Boolean extractTables
    ) {
        boolean doExtractImages = extractImages != null && extractImages;
        boolean doExtractTables = extractTables == null || extractTables;

        log.info("Parsing PDF: userId={}, path={}, extractImages={}, extractTables={}", userId, filePath, doExtractImages, doExtractTables);

        // 1. 安全校验
        String securityError = validatePath(filePath);
        if (securityError != null) {
            return buildResult(false, securityError, null);
        }

        // 2. 解析路径 + 用户隔离校验
        String workspaceDir = getWorkspaceDir();
        Path absolutePath = resolveAndValidate(filePath, workspaceDir);
        if (absolutePath == null) {
            return buildResult(false, "Path traversal detected or file not found", null);
        }

        // 3. 多用户安全校验
        if (workspaceConfig != null) {
            String accessError = workspaceConfig.validatePathBelongsToUser(absolutePath.toString(), userId, AGENT_TYPE);
            if (accessError != null) {
                return buildResult(false, accessError, null);
            }
        }

        File pdfFile = absolutePath.toFile();
        if (!pdfFile.exists() || !pdfFile.isFile()) {
            return buildResult(false, "PDF file not found: " + filePath, null);
        }

        // 3. PDFBox 解析
        try (PDDocument document = Loader.loadPDF(pdfFile)) {
            int pageCount = document.getNumberOfPages();
            log.info("PDF loaded: {} pages", pageCount);

            // 提取全文
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);  // 按位置排序，支持双栏
            String fullText = stripper.getText(document);

            // 解析结构化内容
            Map<String, Object> structured = new HashMap<>();

            // 提取标题（第一页前几行中字体最大的行 → 简化：取第一行非空文本）
            String title = extractTitle(fullText);
            structured.put("title", title);

            // 提取作者（标题后的几行）
            String authors = extractAuthors(fullText);
            structured.put("authors", authors);

            // 提取摘要
            String abstractText = extractAbstract(fullText);
            structured.put("abstract", abstractText);

            // 提取章节
            List<Map<String, String>> sections = extractSections(fullText);
            structured.put("sections", sections);

            // 提取参考文献
            List<String> references = extractReferences(fullText);
            structured.put("references", references);

            // 提取表格（简化实现：基于文本中的表格模式）
            if (doExtractTables) {
                List<Map<String, String>> tables = extractTables(fullText);
                structured.put("tables", tables);
            }

            // 提取图片信息（简化实现：仅统计页码）
            if (doExtractImages) {
                List<Map<String, Object>> images = extractImageInfo(document);
                structured.put("images", images);
            }

            structured.put("pageCount", pageCount);
            structured.put("filePath", filePath);

            return buildResult(true, "OK", structured);

        } catch (Exception e) {
            log.error("Failed to parse PDF {}: {}", filePath, e.getMessage());
            return buildResult(false, "Failed to parse PDF: " + e.getMessage(), null);
        }
    }

    /**
     * 提取标题（简化实现：取第一行非空文本）
     */
    private String extractTitle(String fullText) {
        String[] lines = fullText.split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && trimmed.length() > 5) {
                // 去除可能的页眉、页码
                if (trimmed.matches("\\d+")) continue;
                return trimmed.length() > 200 ? trimmed.substring(0, 200) : trimmed;
            }
        }
        return "Unknown Title";
    }

    /**
     * 提取作者（标题后的几行，简化实现）
     */
    private String extractAuthors(String fullText) {
        String[] lines = fullText.split("\n");
        boolean foundTitle = false;
        StringBuilder authors = new StringBuilder();
        int authorLineCount = 0;

        for (String line : lines) {
            String trimmed = line.trim();
            if (!foundTitle && !trimmed.isEmpty() && trimmed.length() > 5) {
                foundTitle = true;
                continue;
            }
            if (foundTitle && !trimmed.isEmpty()) {
                // 作者行通常包含 @ 或数字（邮箱、机构号）或以逗号分隔
                if (trimmed.contains("@") || trimmed.contains("University") || trimmed.contains("Institute")
                        || trimmed.contains("university") || trimmed.contains("institute")
                        || trimmed.contains(",")) {
                    authors.append(trimmed).append("; ");
                    authorLineCount++;
                }
                if (authorLineCount >= 3 || trimmed.toLowerCase().startsWith("abstract")) {
                    break;
                }
            }
        }

        String result = authors.toString().trim();
        return result.isEmpty() ? "Unknown Authors" : result;
    }

    /**
     * 提取摘要
     */
    private String extractAbstract(String fullText) {
        String lower = fullText.toLowerCase();
        int abstractStart = lower.indexOf("abstract");
        if (abstractStart < 0) {
            return "No abstract found";
        }

        // 跳过 "abstract" 关键字本身
        int contentStart = abstractStart + "abstract".length();
        // 跳过可能的冒号和空格
        while (contentStart < fullText.length() && (fullText.charAt(contentStart) == ':' || fullText.charAt(contentStart) == ' ' || fullText.charAt(contentStart) == '\n')) {
            contentStart++;
        }

        // 查找摘要结束位置（通常是下一个章节标题）
        int abstractEnd = fullText.length();
        String[] nextSectionKeywords = {"\n1 ", "\n1.", "\nIntroduction", "\n1 Introduction", "\nINTRODUCTION"};
        for (String keyword : nextSectionKeywords) {
            int pos = fullText.indexOf(keyword, contentStart);
            if (pos > 0 && pos < abstractEnd) {
                abstractEnd = pos;
            }
        }

        String abstractText = fullText.substring(contentStart, abstractEnd).trim();
        return abstractText.length() > 1000 ? abstractText.substring(0, 1000) + "..." : abstractText;
    }

    /**
     * 提取章节
     */
    private List<Map<String, String>> extractSections(String fullText) {
        List<Map<String, String>> sections = new ArrayList<>();
        Matcher matcher = SECTION_PATTERN.matcher(fullText);

        List<int[]> matches = new ArrayList<>();
        while (matcher.find()) {
            matches.add(new int[]{matcher.start(), matcher.end()});
        }

        for (int i = 0; i < matches.size(); i++) {
            int start = matches.get(i)[1];  // 章节标题后
            int end = (i + 1 < matches.size()) ? matches.get(i + 1)[0] : fullText.length();

            String heading = fullText.substring(matches.get(i)[0], matches.get(i)[1]).trim();
            String content = fullText.substring(start, end).trim();

            // 截断过长内容
            if (content.length() > 3000) {
                content = content.substring(0, 3000) + "... [truncated]";
            }

            Map<String, String> section = new HashMap<>();
            section.put("heading", heading);
            section.put("content", content);
            sections.add(section);
        }

        return sections;
    }

    /**
     * 提取参考文献
     */
    private List<String> extractReferences(String fullText) {
        List<String> references = new ArrayList<>();
        String lower = fullText.toLowerCase();
        int refStart = lower.lastIndexOf("references");
        if (refStart < 0) {
            refStart = lower.lastIndexOf("bibliography");
        }
        if (refStart < 0) {
            return references;
        }

        String refSection = fullText.substring(refStart);
        String[] lines = refSection.split("\n");

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("references") || trimmed.equalsIgnoreCase("bibliography")) {
                continue;
            }
            // 匹配编号引用 [1] 或 1. 格式
            if (trimmed.matches("^\\[\\d+].*") || trimmed.matches("^\\d+\\.\\s+.*")) {
                // 截断过长引用
                if (trimmed.length() > 300) {
                    trimmed = trimmed.substring(0, 300) + "...";
                }
                references.add(trimmed);
            }
        }

        return references;
    }

    /**
     * 提取表格（简化实现：基于文本中的表格模式）
     */
    private List<Map<String, String>> extractTables(String fullText) {
        List<Map<String, String>> tables = new ArrayList<>();
        // 简化实现：查找 "Table" 关键字附近的文本
        String[] lines = fullText.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            if (trimmed.matches("(?i)^Table\\s+\\d+.*")) {
                Map<String, String> table = new HashMap<>();
                table.put("caption", trimmed.length() > 200 ? trimmed.substring(0, 200) : trimmed);

                // 收集表格内容（后续几行直到下一个空行或新的章节标题）
                StringBuilder tableContent = new StringBuilder();
                for (int j = i + 1; j < Math.min(i + 20, lines.length); j++) {
                    String nextLine = lines[j].trim();
                    if (nextLine.isEmpty() || nextLine.matches("(?i)^(Table|Figure|\\d+\\.\\s)")) {
                        break;
                    }
                    tableContent.append(nextLine).append("\n");
                }
                String content = tableContent.toString().trim();
                if (!content.isEmpty()) {
                    table.put("data", content.length() > 500 ? content.substring(0, 500) + "..." : content);
                    tables.add(table);
                }
            }
        }
        return tables;
    }

    /**
     * 提取图片信息（简化实现：仅统计页码和图片数量）
     */
    private List<Map<String, Object>> extractImageInfo(PDDocument document) {
        List<Map<String, Object>> images = new ArrayList<>();
        try {
            for (int i = 0; i < document.getNumberOfPages(); i++) {
                var page = document.getPage(i);
                var resources = page.getResources();
                if (resources != null && resources.getXObjectNames() != null) {
                    for (var name : resources.getXObjectNames()) {
                        var xobject = resources.getXObject(name);
                        if (xobject instanceof org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject) {
                            Map<String, Object> imageInfo = new HashMap<>();
                            imageInfo.put("page", i + 1);
                            imageInfo.put("width", ((org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject) xobject).getWidth());
                            imageInfo.put("height", ((org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject) xobject).getHeight());
                            images.add(imageInfo);
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to extract image info: {}", e.getMessage());
        }
        return images;
    }

    /**
     * 安全校验：检查路径是否合法
     */
    private String validatePath(String filePath) {
        if (filePath.contains("..") || filePath.contains("~")) {
            return "Path traversal not allowed";
        }
        if (Paths.get(filePath).isAbsolute()) {
            return "Absolute paths not allowed, use relative paths";
        }
        if (!filePath.toLowerCase().endsWith(".pdf")) {
            return "Only PDF files are allowed";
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
                log.warn("Path traversal detected: {} resolves to {}", filePath, resolved);
                return null;
            }
            return resolved;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 构建解析结果 JSON
     */
    private String buildResult(boolean success, String message, Map<String, Object> data) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", success);
        result.put("message", message);
        if (data != null) {
            result.putAll(data);
        }
        try {
            return JSONUtil.toJsonStr(result);
        } catch (Exception e) {
            return "{\"success\":false,\"message\":\"" + message + "\"}";
        }
    }
}
