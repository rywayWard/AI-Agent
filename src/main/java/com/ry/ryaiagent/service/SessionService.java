package com.ry.ryaiagent.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;

/**
 * 会话持久化服务
 * 基于 JdbcTemplate 操作 agent_session + session_message 表
 *
 * 新增：第一条用户消息后，异步调用 LLM 生成 5-15 字会话标题
 */
@Service
@Slf4j
public class SessionService {

    private final JdbcTemplate jdbcTemplate;

    private final ObjectProvider<ChatModel> chatModelProvider;

    /** 默认标题占位文本 */
    private static final String DEFAULT_TITLE = "新对话";
    private static final int CONTEXT_MESSAGES = 24;
    private static final int CONTEXT_CODE_POINTS = 12_000;
    private static final int DIGEST_MESSAGE_LIMIT = 8;

    @Value("${app.conversation.digest-enabled:true}")
    private boolean digestEnabled;

    public SessionService(JdbcTemplate jdbcTemplate, ObjectProvider<ChatModel> chatModelProvider) {
        this.jdbcTemplate = jdbcTemplate;
        this.chatModelProvider = chatModelProvider;
    }

    /**
     * 查询指定 agentType 的会话列表（未删除，按 updated_at DESC）
     * 按 userId 过滤，确保用户只能看到自己的会话
     */
    public List<Map<String, Object>> listSessions(String agentType, String userId) {
        if (userId != null && !"default".equals(userId)) {
            String sql = "SELECT session_id, agent_type, title, created_at, updated_at " +
                    "FROM agent_session WHERE is_deleted = false AND agent_type = ? AND user_id = ? " +
                    "ORDER BY updated_at DESC";
            return jdbcTemplate.queryForList(sql, agentType, userId);
        }
        // 兜底：无 userId 时查全部（兼容旧逻辑）
        return listSessions(agentType);
    }

    /**
     * 查询指定 agentType 的会话列表（未删除，不过滤 userId —— 内部/兼容用）
     */
    public List<Map<String, Object>> listSessions(String agentType) {
        String sql = "SELECT session_id, agent_type, title, created_at, updated_at " +
                "FROM agent_session WHERE is_deleted = false AND agent_type = ? " +
                "ORDER BY updated_at DESC";
        return jdbcTemplate.queryForList(sql, agentType);
    }

    /**
     * 查询某会话的所有消息（按 created_at ASC）
     */
    public List<Map<String, Object>> getSessionMessages(String sessionId) {
        String sql = "SELECT id, session_id, agent_type, role, content, tool_name, " +
                "event_type, step_number, created_at " +
                "FROM session_message WHERE session_id = ? AND is_deleted = false " +
                "ORDER BY created_at ASC";
        return jdbcTemplate.queryForList(sql, sessionId);
    }

    /** Fetch only recent conversational turns for model context. */
    public List<Message> loadAgentContext(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return List.of();
        String sql = """
                SELECT id, created_at, role, left(content, ?) AS content
                FROM session_message
                WHERE session_id = ? AND is_deleted = false
                  AND (role = 'user' OR (role = 'assistant' AND event_type = 'answer'))
                  AND content IS NOT NULL
                ORDER BY created_at DESC NULLS LAST, id DESC
                LIMIT ?
                """;
        List<Map<String, Object>> latest;
        try {
            latest = jdbcTemplate.queryForList(sql, CONTEXT_CODE_POINTS + 1, sessionId, CONTEXT_MESSAGES);
        } catch (DataAccessException ex) {
            log.warn("Could not load agent conversation history: {}", ex.getClass().getSimpleName());
            return List.of();
        }
        String digest = digestEnabled && latest.size() == CONTEXT_MESSAGES
                ? loadConversationDigest(sessionId, latest.getLast()) : "";
        return combineContext(latest, digest);
    }

    private String loadConversationDigest(String sessionId, Map<String, Object> windowStart) {
        if (windowStart.get("created_at") == null) return "";
        // Read only the older edge of the raw window and the first user turn.
        String sql = """
                WITH archived AS (
                    SELECT id, created_at, role, left(content, 400) AS content
                    FROM session_message
                    WHERE session_id = ? AND is_deleted = false AND content IS NOT NULL
                      AND (role = 'user' OR (role = 'assistant' AND event_type = 'answer'))
                      AND (created_at, id) < (?, ?)
                    ORDER BY created_at DESC NULLS LAST, id DESC
                    LIMIT ?
                ), opening AS (
                    SELECT id, created_at, role, left(content, 400) AS content
                    FROM session_message
                    WHERE session_id = ? AND is_deleted = false AND role = 'user' AND content IS NOT NULL
                    ORDER BY created_at ASC NULLS FIRST, id ASC LIMIT 1
                )
                SELECT * FROM archived
                UNION
                SELECT * FROM opening
                WHERE (created_at, id) < (SELECT created_at, id FROM archived
                    ORDER BY created_at ASC NULLS FIRST, id ASC LIMIT 1)
                ORDER BY created_at ASC NULLS FIRST, id ASC
                """;
        try {
            return ConversationDigest.summarize(jdbcTemplate.queryForList(sql, sessionId,
                    windowStart.get("created_at"), windowStart.get("id"), DIGEST_MESSAGE_LIMIT, sessionId));
        } catch (DataAccessException ex) {
            log.warn("Could not load older conversation excerpts: {}", ex.getClass().getSimpleName());
            return "";
        }
    }

    static List<Message> combineContext(List<Map<String, Object>> latest, String digest) {
        if (digest.isEmpty()) return contextWindow(latest, CONTEXT_CODE_POINTS);
        int remaining = CONTEXT_CODE_POINTS - digest.codePointCount(0, digest.length());
        var context = new ArrayList<Message>();
        context.add(new UserMessage(digest));
        context.addAll(contextWindow(latest, remaining));
        return List.copyOf(context);
    }

    static List<Message> contextWindow(List<Map<String, Object>> newestFirst, int budget) {
        var selected = new ArrayList<Message>();
        for (var row : newestFirst) {
            if (budget == 0) break;
            String content = (String) row.get("content");
            if (content == null || content.isBlank()) continue;
            int length = content.codePointCount(0, content.length());
            if (length > budget && !selected.isEmpty()) break;
            if (length > budget) {
                content = content.substring(0, content.offsetByCodePoints(0, budget - 1)) + "…";
                length = budget;
            }
            Message message = "user".equals(row.get("role"))
                    ? new UserMessage(content) : new AssistantMessage(content);
            selected.add(message);
            budget -= length;
        }
        return List.copyOf(selected.reversed());
    }

    /**
     * 创建新会话，初始 title 为"新对话"
     */
    public String createSession(String agentType, String title) {
        return createSession(agentType, title, null);
    }

    /**
     * 创建新会话（含 userId），初始 title 为"新对话"
     * userId 为 null 时存储 NULL，应用层 fallback 为 "default"
     */
    public String createSession(String agentType, String title, String userId) {
        String sessionId = UUID.randomUUID().toString().replace("-", "");
        String effectiveTitle = (title != null && !title.isBlank()) ? title : DEFAULT_TITLE;
        String sql = "INSERT INTO agent_session (session_id, agent_type, title, user_id) VALUES (?, ?, ?, ?)";
        jdbcTemplate.update(sql, sessionId, agentType, effectiveTitle, userId);
        log.info("Created session: sessionId={}, agentType={}, userId={}", sessionId, agentType, userId);
        return sessionId;
    }

    /**
     * 保存消息到 session_message
     * 如果是用户消息，且该 session 标题还是默认值"新对话"，异步触发 LLM 生成标题
     */
    public void saveMessage(String sessionId, String agentType, String role,
                            String content, String eventType, Integer stepNumber) {
        String sql = "INSERT INTO session_message " +
                "(session_id, agent_type, role, content, event_type, step_number) " +
                "VALUES (?, ?, ?, ?, ?, ?)";
        jdbcTemplate.update(sql, sessionId, agentType, role, content, eventType, stepNumber);

        // 用户消息 → 异步生成标题（幂等：只有 title="新对话" 时才触发）
        if ("user".equals(role) && content != null && !content.isBlank()) {
            tryAsyncGenerateTitle(sessionId, content);
        }
    }

    /**
     * 更新会话标题
     */
    public void updateTitle(String sessionId, String title) {
        String sql = "UPDATE agent_session SET title = ?, updated_at = CURRENT_TIMESTAMP " +
                "WHERE session_id = ? AND is_deleted = false";
        int rows = jdbcTemplate.update(sql, title, sessionId);
        log.info("Updated session title: sessionId={}, rows={}", sessionId, rows);
    }

    /**
     * 软删除会话（is_deleted = true）
     */
    public void deleteSession(String sessionId) {
        // 软删除会话
        String sql = "UPDATE agent_session SET is_deleted = true, updated_at = CURRENT_TIMESTAMP " +
                "WHERE session_id = ?";
        jdbcTemplate.update(sql, sessionId);
        // 同时软删除该会话的所有消息
        String msgSql = "UPDATE session_message SET is_deleted = true WHERE session_id = ?";
        jdbcTemplate.update(msgSql, sessionId);
        log.info("Soft deleted session: sessionId={}", sessionId);
    }

    /**
     * 根据 sessionId 获取会话信息（含 user_id）
     */
    public Map<String, Object> getSession(String sessionId) {
        String sql = "SELECT session_id, agent_type, title, user_id, created_at, updated_at " +
                "FROM agent_session WHERE session_id = ? AND is_deleted = false";
        List<Map<String, Object>> results = jdbcTemplate.queryForList(sql, sessionId);
        return results.isEmpty() ? null : results.get(0);
    }

    /**
     * 根据 sessionId 获取 userId（用于工具调用时的用户隔离）
     * 返回 null 时应用层 fallback 为 "default"
     */
    public String getUserIdBySessionId(String sessionId) {
        String sql = "SELECT user_id FROM agent_session WHERE session_id = ? AND is_deleted = false";
        List<String> results = jdbcTemplate.queryForList(sql, String.class, sessionId);
        return results.isEmpty() ? null : results.get(0);
    }

    /**
     * 校验会话是否属于指定用户
     * userId 为 null / "default" 时放行（兼容旧数据）
     */
    public boolean isSessionOwnedByUser(String sessionId, String userId) {
        Map<String, Object> session = getSession(sessionId);
        if (session == null) return false;
        Object sessionUserId = session.get("user_id");
        // 会话没有 user_id（旧数据），放行
        if (sessionUserId == null) return true;
        // 当前用户是 default，放行
        if (userId == null || "default".equals(userId)) return true;
        return sessionUserId.toString().equals(userId);
    }

    /**
     * 获取会话的第一条用户消息内容（用于前端兜底展示）
     */
    public String getFirstUserMessage(String sessionId) {
        String sql = "SELECT content FROM session_message " +
                "WHERE session_id = ? AND role = 'user' AND is_deleted = false " +
                "ORDER BY created_at ASC LIMIT 1";
        List<String> results = jdbcTemplate.queryForList(sql, String.class, sessionId);
        return results.isEmpty() ? null : results.get(0);
    }

    // ────────────────────── 异步生成标题 ──────────────────────

    /**
     * 异步调用 LLM 生成会话标题（幂等：只有 title="新对话" 时才触发）
     */
    private void tryAsyncGenerateTitle(String sessionId, String userMessage) {
        try {
            // 1. 幂等检查：只有 title 仍是默认值时才生成
            Map<String, Object> session = getSession(sessionId);
            if (session == null) return;
            String currentTitle = (String) session.get("title");
            if (currentTitle != null && !DEFAULT_TITLE.equals(currentTitle)) {
                log.debug("Session {} already has title '{}', skip generation", sessionId, currentTitle);
                return;
            }

            // 2. 异步调用 LLM 生成标题（不阻塞主流程）
            Thread.ofVirtual().name("title-gen-" + sessionId, 0).start(() -> {
                try {
                    String generatedTitle = generateTitleByLLM(userMessage);
                    if (generatedTitle != null && !generatedTitle.isBlank()) {
                        // 再次幂等检查（防止并发）
                        Map<String, Object> latest = getSession(sessionId);
                        if (latest != null && DEFAULT_TITLE.equals(latest.get("title"))) {
                            updateTitle(sessionId, generatedTitle);
                            log.info("Generated title for session {}: {}", sessionId, generatedTitle);
                        }
                    }
                } catch (Exception e) {
                    log.warn("Failed to generate title for session {}: {}", sessionId, e.getMessage());
                    // 降级：取用户消息前 20 字作为标题
                    String fallbackTitle = userMessage.substring(0, Math.min(20, userMessage.length()))
                            .replace("\n", " ").trim();
                    if (!fallbackTitle.isBlank()) {
                        Map<String, Object> latest = getSession(sessionId);
                        if (latest != null && DEFAULT_TITLE.equals(latest.get("title"))) {
                            updateTitle(sessionId, fallbackTitle);
                            log.info("Fallback title for session {}: {}", sessionId, fallbackTitle);
                        }
                    }
                }
            });
        } catch (Exception e) {
            log.warn("Failed to trigger title generation for session {}: {}", sessionId, e.getMessage());
        }
    }

    /**
     * 调用 LLM 生成简短会话标题（5-15 个汉字）
     */
    private String generateTitleByLLM(String userMessage) {
        ChatModel chatModel = chatModelProvider.getIfAvailable();
        if (chatModel == null) {
            log.warn("ChatModel not available, skip title generation");
            return null;
        }

        String prompt = "请根据以下用户消息，生成一个简短的会话标题，要求5-15个汉字，提炼核心问题，不要加引号、不要加标点、不要换行，只输出标题文本：\n\n" + userMessage;

        try {
            String result = ChatClient.builder(chatModel)
                    .build()
                    .prompt()
                    .user(prompt)
                    .call()
                    .content();

            if (result != null) {
                // 清理 LLM 可能返回的引号、换行等
                result = result.trim()
                        .replaceAll("^[\"'「『]", "")
                        .replaceAll("[\"'」』]$", "")
                        .replaceAll("[\\n\\r]", "")
                        .trim();
                // 限制长度
                if (result.length() > 30) {
                    result = result.substring(0, 30);
                }
            }
            return result;
        } catch (Exception e) {
            log.warn("LLM title generation failed: {}", e.getMessage());
            return null;
        }
    }
}
