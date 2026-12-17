package com.ry.ryaiagent.agent.code;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ry.ryaiagent.tool.CodeExecutionTool;
import com.ry.ryaiagent.tool.FileReadTool;
import com.ry.ryaiagent.tool.FileWriteTool;
import com.ry.ryaiagent.tool.WebSearchTool;
import com.ry.ryaiagent.tools.TerminateTool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * CodeCraftsmanAgent 单元测试
 * 测试 Prompt 加载、工具注册、Flux 流式输出、SSE 事件格式
 *
 * 注意：think/act 依赖真实 LLM（DashScope），需要配置 API Key
 *      以下测试聚焦于不依赖 LLM 调用的逻辑：Prompt 加载、工具绑定、Flux 事件格式
 *      ChatModel 使用 Stub，避免真实 API 调用
 */
class CodeCraftsmanAgentTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path tempDir;

    private ToolCallback[] tools;
    private String systemPrompt;
    private ChatModel mockChatModel;

    @BeforeEach
    void setUp() {
        FileReadTool fileReadTool = new FileReadTool(tempDir.toString());
        FileWriteTool fileWriteTool = new FileWriteTool(tempDir.toString());
        CodeExecutionTool codeExecutionTool = new CodeExecutionTool(false, "test", 10, tempDir.toString());
        WebSearchTool webSearchTool = new WebSearchTool("");
        TerminateTool terminateTool = new TerminateTool();

        tools = ToolCallbacks.from(fileReadTool, fileWriteTool, codeExecutionTool, webSearchTool, terminateTool);

        // 加载 System Prompt
        systemPrompt = CodeCraftsmanAgent.loadPrompt("prompts/code-craftsman.txt");

        // Mock ChatModel（避免真实 API 调用）
        mockChatModel = prompt -> { throw new AssertionError("Unexpected model call"); };
    }

    @Test
    @DisplayName("Prompt 文件加载成功 - 非空且包含关键内容")
    void testPromptLoading() {
        assertNotNull(systemPrompt);
        assertFalse(systemPrompt.isBlank());
        assertTrue(systemPrompt.contains("Code Craftsman"));
        assertTrue(systemPrompt.contains("ReAct"));
        assertTrue(systemPrompt.contains("executeCode"));
        assertTrue(systemPrompt.contains("readFile"));
        assertTrue(systemPrompt.contains("writeFile"));
        assertTrue(systemPrompt.contains("searchStackOverflow"));
    }

    @Test
    @DisplayName("Agent 实例化 - 名称和 Prompt 正确设置")
    void testAgentInstantiation() {
        CodeCraftsmanAgent agent = new CodeCraftsmanAgent(tools, mockChatModel, systemPrompt, 0.3, 10);

        assertEquals("codeCraftsman", agent.getName());
        assertEquals(systemPrompt, agent.getSystemPrompt());
        assertEquals(10, agent.getMaxSteps());
        assertNotNull(agent.getNextStepPrompt());
        assertNotNull(agent.getAvailableTools());
        assertEquals(5, agent.getAvailableTools().length);
        assertNotNull(agent.getCustomChatOptions());
        assertNotNull(agent.getChatClient());
    }

    @Test
    @DisplayName("Flux 输出 - 空消息返回 error 事件")
    void testFluxEmptyMessage() {
        CodeCraftsmanAgent agent = new CodeCraftsmanAgent(tools, mockChatModel, systemPrompt, 0.3, 10);

        AtomicReference<String> firstEvent = new AtomicReference<>();
        AtomicInteger eventCount = new AtomicInteger(0);

        agent.runFlux("")
                .doOnNext(event -> {
                    if (eventCount.get() == 0) {
                        firstEvent.set(event);
                    }
                    eventCount.incrementAndGet();
                })
                .blockLast();

        assertEquals(1, eventCount.get());
        assertNotNull(firstEvent.get());

        // 验证 error 事件
        try {
            Map<String, Object> event = MAPPER.readValue(firstEvent.get(), Map.class);
            assertEquals("error", event.get("type"));
            assertTrue(((String) event.get("content")).contains("empty"));
        } catch (Exception e) {
            fail("Event is not valid JSON: " + firstEvent.get());
        }
    }

    @Test
    @DisplayName("Flux 输出 - 事件为合法 JSON 格式")
    void testFluxEventJsonFormat() {
        CodeCraftsmanAgent agent = new CodeCraftsmanAgent(tools, mockChatModel, systemPrompt, 0.3, 10);

        java.util.List<String> events = new java.util.ArrayList<>();
        agent.runFlux("")
                .doOnNext(events::add)
                .blockLast();

        assertFalse(events.isEmpty());
        for (String event : events) {
            try {
                Map<String, Object> parsed = MAPPER.readValue(event, Map.class);
                assertNotNull(parsed.get("type"));
                assertNotNull(parsed.get("content"));
                assertNotNull(parsed.get("step"));
                assertNotNull(parsed.get("timestamp"));
            } catch (Exception e) {
                fail("Invalid JSON event: " + event + ", error: " + e.getMessage());
            }
        }
    }

    @Test
    @DisplayName("SSE 事件类型常量定义正确")
    void testEventConstants() {
        assertEquals("thinking", CodeCraftsmanAgent.EVENT_THINKING);
        assertEquals("tool_call", CodeCraftsmanAgent.EVENT_TOOL_CALL);
        assertEquals("tool_result", CodeCraftsmanAgent.EVENT_TOOL_RESULT);
        assertEquals("answer", CodeCraftsmanAgent.EVENT_ANSWER);
        assertEquals("step", CodeCraftsmanAgent.EVENT_STEP);
        assertEquals("done", CodeCraftsmanAgent.EVENT_DONE);
        assertEquals("error", CodeCraftsmanAgent.EVENT_ERROR);
    }

    @Test
    @DisplayName("loadPrompt - 不存在的文件抛出异常")
    void testLoadPromptNotFound() {
        assertThrows(RuntimeException.class, () -> {
            CodeCraftsmanAgent.loadPrompt("prompts/nonexistent.txt");
        });
    }
}
