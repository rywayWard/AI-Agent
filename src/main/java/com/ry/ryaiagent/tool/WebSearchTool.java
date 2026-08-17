package com.ry.ryaiagent.tool;

import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.select.Elements;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * StackOverflow 联网搜索工具
 * 主方案：Stack Exchange API（免费，无需 API Key）
 * 备选方案：Google 搜索结果抓取（需 SearchAPI Key）
 * 降级方案：Hutool HTTP 请求 Stack Exchange API
 */
@Slf4j
public class WebSearchTool {

    /** Stack Exchange API 搜索端点 */
    private static final String STACKEXCHANGE_API = "https://api.stackexchange.com/2.3/search/advanced";

    /** SearchAPI 端点（备选） */
    private final String searchApiKey;

    public WebSearchTool(String searchApiKey) {
        this.searchApiKey = searchApiKey;
    }

    @Tool(description = "Search Stack Overflow for programming solutions. " +
            "Returns top-voted answers with code snippets. " +
            "Use this when you need to find solutions to technical problems or best practices.")
    public String searchStackOverflow(
            @ToolParam(description = "Search query, e.g. 'Spring Boot async exception handling' or 'Python pandas groupby aggregate'") String query,
            @ToolParam(description = "Programming language filter: java, python, javascript, typescript, go, rust, cpp, sql", required = false) String language,
            @ToolParam(description = "Max number of results, default 5, max 10", required = false) Integer limit
    ) {
        int maxResults = (limit != null && limit > 0 && limit <= 10) ? limit : 5;
        log.info("Searching StackOverflow: query='{}', language='{}', limit={}", query, language, maxResults);

        // 1. 使用 Stack Exchange API 搜索
        try {
            String result = searchViaStackExchange(query, language, maxResults);
            if (result != null && !result.contains("\"results\":[]")) {
                return result;
            }
        } catch (Exception e) {
            log.warn("Stack Exchange API search failed: {}", e.getMessage());
        }

        // 2. 降级：使用 SearchAPI（如果配置了 Key）
        if (searchApiKey != null && !searchApiKey.isEmpty()) {
            try {
                return searchViaSearchApi(query, language, maxResults);
            } catch (Exception e) {
                log.warn("SearchAPI search failed: {}", e.getMessage());
            }
        }

        // 3. 最终降级：返回提示信息
        return buildResult(new ArrayList<>(), 0, "All search methods failed. Please check network connectivity.");
    }

    /**
     * 方案一：Stack Exchange API 搜索
     */
    private String searchViaStackExchange(String query, String language, int limit) {
        StringBuilder urlBuilder = new StringBuilder(STACKEXCHANGE_API);
        urlBuilder.append("?order=desc&sort=relevance&site=stackoverflow");
        urlBuilder.append("&q=").append(URLEncoder.encode(query, StandardCharsets.UTF_8));
        urlBuilder.append("&pagesize=").append(limit);
        urlBuilder.append("&filter=withbody");  // 包含回答正文

        if (language != null && !language.isEmpty()) {
            urlBuilder.append("&tagged=").append(URLEncoder.encode(language, StandardCharsets.UTF_8));
        }

        String response = HttpUtil.get(urlBuilder.toString(), 10000);
        log.info("Stack Exchange API response length: {}", response.length());

        // 解析 JSON 响应
        return parseStackExchangeResponse(response, limit);
    }

    /**
     * 方案二：SearchAPI 搜索
     */
    private String searchViaSearchApi(String query, String language, int limit) {
        StringBuilder urlBuilder = new StringBuilder("https://www.searchapi.io/api/v1/search");
        urlBuilder.append("?engine=google_stack_overflow");
        urlBuilder.append("&q=").append(URLEncoder.encode(query, StandardCharsets.UTF_8));
        urlBuilder.append("&num=").append(limit);
        urlBuilder.append("&api_key=").append(searchApiKey);

        if (language != null && !language.isEmpty()) {
            urlBuilder.append("&hl=").append(language);
        }

        String response = HttpUtil.get(urlBuilder.toString(), 10000);
        return parseSearchApiResponse(response, limit);
    }

    /**
     * 解析 Stack Exchange API 响应
     */
    private String parseStackExchangeResponse(String jsonResponse, int limit) {
        try {
            Map<String, Object> responseMap = JSONUtil.toBean(jsonResponse, Map.class);
            List<Map<String, Object>> items = (List<Map<String, Object>>) responseMap.get("items");

            if (items == null || items.isEmpty()) {
                return buildResult(new ArrayList<>(), 0, "No results found on Stack Overflow");
            }

            List<Map<String, Object>> results = new ArrayList<>();
            int count = 0;
            for (Map<String, Object> item : items) {
                if (count >= limit) break;

                Map<String, Object> result = new HashMap<>();
                result.put("title", item.getOrDefault("title", ""));
                result.put("url", item.getOrDefault("link", ""));
                result.put("score", item.getOrDefault("score", 0));

                // 提取回答摘要（截取前 500 字符）
                String body = (String) item.getOrDefault("body", "");
                if (body != null && !body.isEmpty()) {
                    // 去除 HTML 标签
                    String plainText = Jsoup.parse(body).text();
                    result.put("answer", plainText.length() > 500 ? plainText.substring(0, 500) + "..." : plainText);
                } else {
                    result.put("answer", "No answer content available");
                }

                results.add(result);
                count++;
            }

            int totalFound = responseMap.containsKey("total") ? ((Number) responseMap.get("total")).intValue() : items.size();
            return buildResult(results, totalFound, "OK");

        } catch (Exception e) {
            log.error("Failed to parse Stack Exchange response: {}", e.getMessage());
            return buildResult(new ArrayList<>(), 0, "Failed to parse search results: " + e.getMessage());
        }
    }

    /**
     * 解析 SearchAPI 响应
     */
    private String parseSearchApiResponse(String jsonResponse, int limit) {
        try {
            Map<String, Object> responseMap = JSONUtil.toBean(jsonResponse, Map.class);
            List<Map<String, Object>> organicResults = (List<Map<String, Object>>) responseMap.get("organic_results");

            if (organicResults == null || organicResults.isEmpty()) {
                return buildResult(new ArrayList<>(), 0, "No results found via SearchAPI");
            }

            List<Map<String, Object>> results = new ArrayList<>();
            int count = 0;
            for (Map<String, Object> item : organicResults) {
                if (count >= limit) break;

                Map<String, Object> result = new HashMap<>();
                result.put("title", item.getOrDefault("title", ""));
                result.put("url", item.getOrDefault("link", ""));
                result.put("answer", item.getOrDefault("snippet", ""));
                result.put("score", 0);

                results.add(result);
                count++;
            }

            return buildResult(results, organicResults.size(), "OK");

        } catch (Exception e) {
            log.error("Failed to parse SearchAPI response: {}", e.getMessage());
            return buildResult(new ArrayList<>(), 0, "Failed to parse search results: " + e.getMessage());
        }
    }

    /**
     * 构建搜索结果 JSON
     */
    private String buildResult(List<Map<String, Object>> results, int totalFound, String message) {
        Map<String, Object> result = new HashMap<>();
        result.put("results", results);
        result.put("totalFound", totalFound);
        result.put("message", message);
        try {
            return JSONUtil.toJsonStr(result);
        } catch (Exception e) {
            return "{\"results\":[],\"totalFound\":0,\"message\":\"" + message + "\"}";
        }
    }
}
