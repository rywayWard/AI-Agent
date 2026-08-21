package com.ry.ryaiagent.controller;

import com.ry.ryaiagent.service.SessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 会话管理 REST 接口
 * 所有操作自动按当前登录用户的 userId 过滤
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
     * 查询当前用户的会话列表
     */
    @Operation(summary = "获取会话列表", description = "按 agentType 查询当前用户的会话列表")
    @GetMapping("/list")
    public ResponseEntity<List<Map<String, Object>>> listSessions(
            @RequestParam("agentType") String agentType) {
        String userId = getCurrentUserId();
        log.info("List sessions: agentType={}, userId={}", agentType, userId);
        List<Map<String, Object>> sessions = sessionService.listSessions(agentType, userId);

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
     * 获取会话全部历史消息（校验归属）
     */
    @Operation(summary = "获取会话消息", description = "获取指定会话的所有消息（仅限自己的会话）")
    @GetMapping("/{sessionId}/messages")
    public ResponseEntity<?> getSessionMessages(@PathVariable String sessionId) {
        String userId = getCurrentUserId();
        // 校验会话归属
        if (!sessionService.isSessionOwnedByUser(sessionId, userId)) {
            return ResponseEntity.status(403).body(Map.of("error", "Forbidden", "message", "无权访问该会话"));
        }
        log.info("Get session messages: sessionId={}, userId={}", sessionId, userId);
        List<Map<String, Object>> messages = sessionService.getSessionMessages(sessionId);
        return ResponseEntity.ok(messages);
    }

    /**
     * POST /api/session/create
     * 创建新会话，自动绑定当前用户
     */
    @Operation(summary = "创建会话", description = "创建新会话，自动绑定当前用户")
    @PostMapping("/create")
    public ResponseEntity<Map<String, Object>> createSession(
            @RequestBody Map<String, String> body) {
        String agentType = body.get("agentType");
        String title = body.getOrDefault("title", "新对话");
        String userId = getCurrentUserId();
        log.info("Create session: agentType={}, title={}, userId={}", agentType, title, userId);

        String sessionId = sessionService.createSession(agentType, title, userId);
        Map<String, Object> result = new HashMap<>();
        result.put("sessionId", sessionId);
        result.put("agentType", agentType);
        result.put("title", title);
        result.put("userId", userId);
        return ResponseEntity.ok(result);
    }

    /**
     * PUT /api/session/{sessionId}/title
     * 更新会话标题（校验归属）
     */
    @Operation(summary = "更新会话标题", description = "更新指定会话的标题（仅限自己的会话）")
    @PutMapping("/{sessionId}/title")
    public ResponseEntity<Map<String, Object>> updateTitle(
            @PathVariable String sessionId,
            @RequestBody Map<String, String> body) {
        String userId = getCurrentUserId();
        if (!sessionService.isSessionOwnedByUser(sessionId, userId)) {
            return ResponseEntity.status(403).body(Map.of("error", "Forbidden", "message", "无权操作该会话"));
        }
        String title = body.get("title");
        log.info("Update session title: sessionId={}, userId={}", sessionId, userId);
        sessionService.updateTitle(sessionId, title);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("sessionId", sessionId);
        return ResponseEntity.ok(result);
    }

    /**
     * DELETE /api/session/{sessionId}
     * 软删除会话（校验归属）
     */
    @Operation(summary = "删除会话", description = "软删除指定会话（仅限自己的会话）")
    @DeleteMapping("/{sessionId}")
    public ResponseEntity<Map<String, Object>> deleteSession(@PathVariable String sessionId) {
        String userId = getCurrentUserId();
        if (!sessionService.isSessionOwnedByUser(sessionId, userId)) {
            return ResponseEntity.status(403).body(Map.of("error", "Forbidden", "message", "无权删除该会话"));
        }
        log.info("Delete session: sessionId={}, userId={}", sessionId, userId);
        sessionService.deleteSession(sessionId);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("sessionId", sessionId);
        return ResponseEntity.ok(result);
    }

    // ────────────────────── 工具方法 ──────────────────────

    private String getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "default";
    }
}
