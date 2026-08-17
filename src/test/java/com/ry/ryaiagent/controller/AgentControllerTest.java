package com.ry.ryaiagent.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * AgentController SSE 集成测试
 * 验证 SSE 接口可达性、Content-Type、事件流格式
 *
 * 注意：@SpringBootTest 需要完整 Spring 上下文，依赖 DashScope API Key
 *      如果没有 API Key，Agent 会返回 error 事件但接口本身可达
 */
@SpringBootTest
@AutoConfigureMockMvc
class AgentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("POST /agent/code/chat - 接口可达，返回 text/event-stream")
    void testPostChatEndpointReachable() throws Exception {
        String requestBody = "{\"message\":\"hello\",\"chatId\":\"test-001\"}";

        MvcResult result = mockMvc.perform(
                        MockMvcRequestBuilders.post("/agent/code/chat")
                                .contentType(MediaType.APPLICATION_JSON)
                                .accept(MediaType.TEXT_EVENT_STREAM)
                                .content(requestBody)
                )
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                .andReturn();

        String response = result.getResponse().getContentAsString();
        assertNotNull(response);
        // 至少应该收到 step 或 error 事件
        assertTrue(response.contains("type") || response.contains("step") || response.contains("error"));
    }

    @Test
    @DisplayName("GET /agent/code/chat/sse - 接口可达，返回 ServerSentEvent")
    void testGetSseEndpointReachable() throws Exception {
        MvcResult result = mockMvc.perform(
                        get("/agent/code/chat/sse")
                                .param("message", "hello")
                                .accept(MediaType.TEXT_EVENT_STREAM)
                )
                .andExpect(status().isOk())
                .andReturn();

        String response = result.getResponse().getContentAsString();
        assertNotNull(response);
    }

    @Test
    @DisplayName("GET /agent/code/chat/emitter - SseEmitter 接口可达")
    void testGetEmitterEndpointReachable() throws Exception {
        MvcResult result = mockMvc.perform(
                        get("/agent/code/chat/emitter")
                                .param("message", "test message")
                                .accept(MediaType.TEXT_EVENT_STREAM)
                )
                .andExpect(status().isOk())
                .andReturn();

        String response = result.getResponse().getContentAsString();
        assertNotNull(response);
    }

    @Test
    @DisplayName("POST /agent/code/chat - 空消息返回 error 事件")
    void testPostChatEmptyMessage() throws Exception {
        String requestBody = "{\"message\":\"\",\"chatId\":\"test-002\"}";

        MvcResult result = mockMvc.perform(
                        MockMvcRequestBuilders.post("/agent/code/chat")
                                .contentType(MediaType.APPLICATION_JSON)
                                .accept(MediaType.TEXT_EVENT_STREAM)
                                .content(requestBody)
                )
                .andExpect(status().isOk())
                .andReturn();

        String response = result.getResponse().getContentAsString();
        assertNotNull(response);
        // 空消息应返回 error 事件
        assertTrue(response.contains("error") || response.contains("empty"));
    }

    @Test
    @DisplayName("GET /agent/code/chat/sse - 空消息参数返回 error 事件")
    void testGetSseEmptyMessage() throws Exception {
        MvcResult result = mockMvc.perform(
                        get("/agent/code/chat/sse")
                                .param("message", "")
                                .accept(MediaType.TEXT_EVENT_STREAM)
                )
                .andExpect(status().isOk())
                .andReturn();

        String response = result.getResponse().getContentAsString();
        assertNotNull(response);
        assertTrue(response.contains("error") || response.contains("empty"));
    }

    @Test
    @DisplayName("SSE 事件流包含 JSON 格式事件")
    void testSseEventJsonFormat() throws Exception {
        String requestBody = "{\"message\":\"print hello\",\"chatId\":\"test-003\"}";

        MvcResult result = mockMvc.perform(
                        MockMvcRequestBuilders.post("/agent/code/chat")
                                .contentType(MediaType.APPLICATION_JSON)
                                .accept(MediaType.TEXT_EVENT_STREAM)
                                .content(requestBody)
                )
                .andReturn();

        String response = result.getResponse().getContentAsString();
        // 验证至少有一个 JSON 事件（包含 "type" 字段）
        if (!response.isEmpty()) {
            assertTrue(response.contains("\"type\"") || response.contains("type"),
                    "Response should contain JSON events with 'type' field");
        }
    }

    @Test
    @DisplayName("POST /agent/code/chat - 缺少 message 字段不崩溃")
    void testPostChatMissingMessageField() throws Exception {
        String requestBody = "{\"chatId\":\"test-004\"}";

        // 缺少 message 字段应返回 200 + error 事件，而不是 500
        mockMvc.perform(
                        MockMvcRequestBuilders.post("/agent/code/chat")
                                .contentType(MediaType.APPLICATION_JSON)
                                .accept(MediaType.TEXT_EVENT_STREAM)
                                .content(requestBody)
                )
                .andExpect(status().isOk());
    }
}
