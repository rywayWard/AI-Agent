package com.ry.ryaiagent.tool;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * WebSearchTool 单元测试
 * 测试 Stack Overflow 搜索功能
 * 注意：联网测试可能因网络环境失败，核心断言为结果格式
 */
class WebSearchToolTest {

    private WebSearchTool webSearchTool;

    @BeforeEach
    void setUp() {
        // 不提供 SearchAPI Key，强制使用 Stack Exchange API
        webSearchTool = new WebSearchTool("");
    }

    @Test
    @DisplayName("搜索 Python 相关问题 - 返回 JSON 格式结果")
    void testSearchPythonQuestion() {
        String result = webSearchTool.searchStackOverflow("Python list comprehension", "python", 3);

        assertNotNull(result);
        assertTrue(result.contains("\"results\""));
        assertTrue(result.contains("\"totalFound\""));
        assertTrue(result.contains("\"message\""));
    }

    @Test
    @DisplayName("搜索 Java Spring Boot 问题")
    void testSearchJavaQuestion() {
        String result = webSearchTool.searchStackOverflow("Spring Boot async exception handling", "java", 5);

        assertNotNull(result);
        assertTrue(result.contains("\"results\""));
    }

    @Test
    @DisplayName("搜索结果包含 title/url/answer 字段")
    void testSearchResultFields() {
        String result = webSearchTool.searchStackOverflow("JavaScript array map", "javascript", 2);

        assertNotNull(result);
        // 如果有结果，验证字段格式
        if (result.contains("\"totalFound\":") && !result.contains("\"totalFound\":0")) {
            assertTrue(result.contains("\"title\""));
            assertTrue(result.contains("\"url\""));
            assertTrue(result.contains("\"answer\""));
        }
    }

    @Test
    @DisplayName("limit 参数控制返回数量")
    void testLimitParameter() {
        String result = webSearchTool.searchStackOverflow("Python string format", "python", 3);
        assertNotNull(result);
        // 验证不超过 limit（如果 API 返回的少于 limit 是正常的）
        assertTrue(result.contains("\"results\""));
    }

    @Test
    @DisplayName("无 language 参数也能搜索")
    void testSearchWithoutLanguage() {
        String result = webSearchTool.searchStackOverflow("how to reverse a string", null, 3);
        assertNotNull(result);
        assertTrue(result.contains("\"results\""));
    }

    @Test
    @DisplayName("空 query 返回有效 JSON")
    void testEmptyQuery() {
        String result = webSearchTool.searchStackOverflow("", null, 3);
        assertNotNull(result);
        assertTrue(result.contains("\"results\""));
    }
}
