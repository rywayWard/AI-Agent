package com.ry.ryaiagent.controller;

import com.ry.ryaiagent.service.SessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 会话管理 REST 接口
 */
@RestController
@RequestMapping("/session")
@Tag(name = "Session API", description = "会话管理接口")
@Slf4j
public class SessionController {

    private final SessionService sessionService;

    public SessionController(SessionService sessionService) {
        this.sessionService = sessionService;
    }

    /**
     * GET /api/session/list?agentType=xxx
     * 查询指定 agentType 的会话列表，包含 id、title、createTime
     * 对于 title="新对话" 的会话，额外返回 firstUserMessage 供前端兜底展示
     */
    @Operation(summary = "获取会话列表", description = "按 agentType 查询未删除的会话列表")
    @GetMapping("/list")
    public ResponseEntity<List<Map<String, Object>>> listSessions(
            @RequestParam("agentType") String agentType) {
        log.info("List sessions: agentType={}", agentType);
        List<Map<String, Object>> sessions = sessionService.listSessions(agentType);

        // 对于 title="新对话" 的会话，附加第一条用户消息供前端兜底展示
        for (Map<String, Object> session : sessions) {
            String title = (String) session.get("title");
            if ("新对话".equals(title)) {
                String sessionId = (String) session.get("session_id");
                String firstMsg = sessionService.getFirstUserMessage(sessionId);
                if (firstMsg != null && !firstMsg.isBlank()) {
                    session.put("firstUserMessage", firstMsg.substring(0, Math.min(50, firstMsg.length())));
                }
            }
        }

        return ResponseEntity.ok(sessions);
    }

    /**
     * GET /api/session/{sessionId}/messages
     * 获取会话全部历史消息，供前端切换会话时加载
     */
    @Operation(summary = "获取会话消息", description = "获取指定会话的所有消息，按 created_at ASC 排序")
    @GetMapping("/{sessionId}/messages")
    public ResponseEntity<List<Map<String, Object>>> getSessionMessages(
            @PathVariable String sessionId) {
        log.info("Get session messages: sessionId={}", sessionId);
        List<Map<String, Object>> messages = sessionService.getSessionMessages(sessionId);
        return ResponseEntity.ok(messages);
    }

    /**
     * POST /api/session/create
     * 创建新会话，初始 title 为"新对话"
     */
    @Operation(summary = "创建会话", description = "创建新会话，返回 sessionId")
    @PostMapping("/create")
    public ResponseEntity<Map<String, Object>> createSession(
            @RequestBody Map<String, String> body) {
        String agentType = body.get("agentType");
        String title = body.getOrDefault("title", "新对话");
        String userId = body.get("userId");
        log.info("Create session: agentType={}, title={}, userId={}", agentType, title, userId);

        String sessionId = sessionService.createSession(agentType, title, userId);
        Map<String, Object> result = new HashMap<>();
        result.put("sessionId", sessionId);
        result.put("agentType", agentType);
        result.put("title", title);
        if (userId != null && !userId.isBlank()) {
            result.put("userId", userId);
        }
        return ResponseEntity.ok(result);
    }

    /**
     * PUT /api/session/{sessionId}/title
     * 更新会话标题
     */
    @Operation(summary = "更新会话标题", description = "更新指定会话的标题")
    @PutMapping("/{sessionId}/title")
    public ResponseEntity<Map<String, Object>> updateTitle(
            @PathVariable String sessionId,
            @RequestBody Map<String, String> body) {
        String title = body.get("title");
        log.info("Update session title: sessionId={}, title={}", sessionId, title);
        sessionService.updateTitle(sessionId, title);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("sessionId", sessionId);
        return ResponseEntity.ok(result);
    }

    /**
     * DELETE /api/session/{sessionId}
     * 软删除会话
     */
    @Operation(summary = "删除会话", description = "软删除指定会话（is_deleted=true）")
    @DeleteMapping("/{sessionId}")
    public ResponseEntity<Map<String, Object>> deleteSession(
            @PathVariable String sessionId) {
        log.info("Delete session: sessionId={}", sessionId);
        sessionService.deleteSession(sessionId);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("sessionId", sessionId);
        return ResponseEntity.ok(result);
    }
}
