package com.ry.ryaiagent.skill;

import cn.hutool.http.HttpUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 参考文献格式化 Skill
 * 根据 arXiv ID 调用 arXiv 公开 API，输出 GB/T 7714 标准中文参考文献格式。
 * 以 @Component 注册为 Spring Bean，通过 Spring AI @Tool 注解暴露给 Agent。
 * 运行在 SpringBoot 同一进程，不启动额外子进程。
 */
@Component
@Slf4j
public class ReferenceFormatSkill {

    private static final String ARXIV_API_URL = "https://export.arxiv.org/api/query";
    private static final int TIMEOUT_MS = 30000;

    @Tool(description = "Format an arXiv paper reference in GB/T 7714 Chinese standard citation format. "
            + "Fetches paper metadata from arXiv API and outputs a properly formatted reference string. "
            + "Example output: 'BROWN T, MANN B. Language Models are Few-Shot Learners[EB/OL]. arXiv preprint arXiv:2005.14165, 2020. https://arxiv.org/abs/2005.14165'")
    public String formatArxivReference(
            @ToolParam(description = "arXiv paper ID, e.g. '2302.05922' or 'arxiv:2302.05922' (prefix will be stripped automatically)")
            String arxivId
    ) {
        // 1. 清洗 arxivId
        String cleanId = sanitizeArxivId(arxivId);
        if (cleanId == null) {
            return "Error: Invalid arXiv ID format '" + arxivId + "'. Expected format: XXXX.XXXXX (e.g. 2302.05922)";
        }

        log.info("Formatting arXiv reference for ID: {}", cleanId);

        // 2. 调用 arXiv API
        String xml;
        try {
            String url = ARXIV_API_URL + "?id_list=" + URLEncoder.encode(cleanId, StandardCharsets.UTF_8);
            xml = HttpUtil.createGet(url)
                    .setMaxRedirectCount(3)
                    .timeout(TIMEOUT_MS)
                    .execute()
                    .body();
        } catch (Exception e) {
            log.error("Failed to fetch arXiv metadata for {}: {}", cleanId, e.getMessage());
            return "Error: Network error when querying arXiv API for ID '" + cleanId + "': " + e.getMessage();
        }

        // 3. 解析 XML
        if (xml == null || xml.isEmpty() || !xml.contains("<entry>")) {
            return "Error: No paper found on arXiv for ID '" + cleanId + "'. Please verify the ID is correct.";
        }

        try {
            String[] entries = xml.split("<entry>");
            // 第一个 split 结果是 header，从 index 1 开始是真正的 entry
            if (entries.length < 2) {
                return "Error: No paper found on arXiv for ID '" + cleanId + "'.";
            }

            String entry = entries[1];

            // 提取标题
            String title = extractXmlTag(entry, "title").replaceAll("\\s+", " ").trim();
            if (title.isEmpty()) {
                return "Error: Could not extract title from arXiv entry for ID '" + cleanId + "'.";
            }

            // 提取作者列表
            List<String> authors = new ArrayList<>();
            String[] authorParts = entry.split("<author>");
            for (int j = 1; j < authorParts.length; j++) {
                String authorName = extractXmlTag(authorParts[j], "name").trim();
                if (!authorName.isEmpty()) {
                    authors.add(authorName);
                }
            }

            // 提取发布年份
            String published = extractXmlTag(entry, "published");
            String year = "";
            if (published.length() >= 4) {
                year = published.substring(0, 4);
            }

            // 提取论文 URL
            String paperUrl = extractXmlTag(entry, "id").trim();
            if (paperUrl.isEmpty()) {
                paperUrl = "https://arxiv.org/abs/" + cleanId;
            }

            // 检查是否为勘误/错误 entry（arXiv 有时会返回错误页面的 entry）
            if (title.toLowerCase().contains("error") && authors.isEmpty()) {
                return "Error: arXiv returned an error entry for ID '" + cleanId + "'. The paper may not exist.";
            }

            // 4. 格式化 GB/T 7714
            return formatGBT7714(title, authors, year, cleanId, paperUrl);

        } catch (Exception e) {
            log.error("Failed to parse arXiv XML for {}: {}", cleanId, e.getMessage());
            return "Error: Failed to parse arXiv response for ID '" + cleanId + "': " + e.getMessage();
        }
    }

    /**
     * 清洗 arxivId，去除常见前缀和版本号
     * 支持格式: "2302.05922", "arxiv:2302.05922", "arXiv:2302.05922v2", "2302.05922v1"
     * @return 清洗后的纯 ID，格式无效返回 null
     */
    private String sanitizeArxivId(String rawId) {
        if (rawId == null || rawId.isBlank()) return null;
        String id = rawId.trim();
        // 去除常见前缀
        id = id.replaceAll("(?i)^arxiv[:\\s]*", "");
        // 去除版本号后缀
        id = id.replaceAll("v\\d+$", "");
        // 去除 URL 前缀
        id = id.replaceAll("^https?://arxiv\\.org/abs/", "");
        // 验证格式：新旧 ID 格式
        // 新格式: YYMM.NNNNN 或 YYMM.NNNNNN (如 2302.05922)
        // 旧格式: category/NNNNNNN (如 math.GT/0309136)
        if (id.matches("\\d{4}\\.\\d{4,6}") || id.matches("[a-z\\-]+\\.[A-Z]{2}/\\d{7}")) {
            return id;
        }
        return null;
    }

    /**
     * 格式化为 GB/T 7714 标准参考文献格式
     * 预印本格式：作者. 标题[EB/OL]. arXiv preprint arXiv:XXXX.XXXXX, YYYY. URL
     */
    private String formatGBT7714(String title, List<String> authors, String year, String arxivId, String url) {
        StringBuilder sb = new StringBuilder();

        // 作者格式：姓在前名缩写在后，多作者用逗号分隔，3人以上加"等"
        if (authors.isEmpty()) {
            sb.append("ANONYMOUS");
        } else if (authors.size() <= 3) {
            List<String> formattedAuthors = new ArrayList<>();
            for (String author : authors) {
                formattedAuthors.add(formatAuthorName(author));
            }
            sb.append(String.join(", ", formattedAuthors));
        } else {
            // 3人以上：前3人 + "等"
            List<String> formattedAuthors = new ArrayList<>();
            for (int i = 0; i < Math.min(3, authors.size()); i++) {
                formattedAuthors.add(formatAuthorName(authors.get(i)));
            }
            sb.append(String.join(", ", formattedAuthors)).append(", et al");
        }

        sb.append(". ");

        // 标题
        sb.append(title);

        // 文献类型标识：[EB/OL] = 电子公告/在线
        sb.append("[EB/OL]. ");

        // 来源 + arXiv ID
        sb.append("arXiv preprint arXiv:").append(arxivId);

        // 年份
        if (!year.isEmpty()) {
            sb.append(", ").append(year);
        }

        sb.append(". ");

        // URL
        sb.append(url);

        return sb.toString();
    }

    /**
     * 格式化单个作者姓名为 GB/T 7714 格式
     * 英文名：姓全大写，名取首字母缩写
     * 例如: "Tom Brown" → "BROWN T", "Yann LeCun" → "LECUN Y"
     * 中文名：保持原样（中文无大小写区分）
     */
    private String formatAuthorName(String name) {
        if (name == null || name.isBlank()) return "";

        // 中文名直接返回
        if (name.matches(".*[\\u4e00-\\u9fff].*")) {
            return name.trim();
        }

        // 英文名处理
        String trimmed = name.trim();
        String[] parts = trimmed.split("\\s+");

        if (parts.length == 1) {
            // 只有一个词，当作姓
            return parts[0].toUpperCase();
        }

        // 最后一个词作为姓，前面的作为名
        String lastName = parts[parts.length - 1].toUpperCase();
        StringBuilder initials = new StringBuilder();
        for (int i = 0; i < parts.length - 1; i++) {
            if (!parts[i].isEmpty()) {
                initials.append(parts[i].charAt(0));
            }
        }

        if (initials.length() == 0) {
            return lastName;
        }

        return lastName + " " + initials.toString().toUpperCase();
    }

    /**
     * 从 XML 中提取标签内容（与 PaperSearchTool 同逻辑）
     */
    private String extractXmlTag(String xml, String tagName) {
        String openTag = "<" + tagName + ">";
        String closeTag = "</" + tagName + ">";
        int start = xml.indexOf(openTag);
        if (start < 0) return "";
        start += openTag.length();
        int end = xml.indexOf(closeTag, start);
        if (end < 0) return "";
        return xml.substring(start, end);
    }
}
