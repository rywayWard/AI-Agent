package com.ry.ryaiagent.chatmemory;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 基于 PostgreSQL session_message 表的 ChatMemoryRepository 实现
 * <p>
 * 供恋爱大师（LoveApp）的 MessageWindowChatMemory 使用，
 * 使对话记忆持久化到数据库，重启后仍可恢复上下文。
 * <p>
 * 全部操作基于 session_message 表，使用 is_deleted 逻辑删除。
 */
@Component
@Slf4j
public class PostgresChatMemoryRepository implements ChatMemoryRepository {

    private final JdbcTemplate jdbcTemplate;

    public PostgresChatMemoryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 获取所有未删除的会话 ID 列表
     */
    @Override
    public List<String> findConversationIds() {
        String sql = "SELECT DISTINCT session_id FROM session_message WHERE is_deleted = false ORDER BY session_id";
        return jdbcTemplate.queryForList(sql, String.class);
    }

    /**
     * 根据会话 ID 获取历史消息（仅 user/assistant 角色用于对话记忆）
     * <p>
     * 只加载 role IN ('user', 'assistant', 'system') 的消息，
     * 按 created_at ASC 排序，排除 is_deleted 的记录。
     */
    @Override
    public List<Message> findByConversationId(String conversationId) {
        String sql = "SELECT role, content FROM session_message " +
                "WHERE session_id = ? AND is_deleted = false " +
                "AND role IN ('user', 'assistant', 'system') " +
                "ORDER BY created_at ASC";
        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            String role = rs.getString("role");
            String content = rs.getString("content");
            return switch (role) {
                case "user" -> new UserMessage(content != null ? content : "");
                case "assistant" -> new AssistantMessage(content != null ? content : "");
                case "system" -> new SystemMessage(content != null ? content : "");
                default -> new UserMessage(content != null ? content : "");
            };
        }, conversationId);
    }

    /**
     * 保存消息到会话（追加模式）
     * <p>
     * 只保存 user/assistant/system 类型的消息到 session_message 表，
     * 避免与 Controller 中已有的 saveMessage 逻辑重复写入。
     * 实际使用中，Controller 的 saveMessage 已负责消息落库，
     * 此方法作为 ChatMemoryRepository 接口的必要实现，采用幂等策略：
     * 对于已有消息（相同 session_id + role + content + created_at 接近）不重复插入。
     */
    @Override
    public void saveAll(String conversationId, List<Message> messages) {
        if (messages == null || messages.isEmpty()) return;
        for (Message message : messages) {
            String role = mapMessageTypeToRole(message);
            String content = message.getText();
            if (content == null || content.isBlank()) continue;

            // 幂等检查：避免与 Controller saveMessage 重复写入
            // 检查最近 1 秒内是否已有相同 session_id + role + content 的记录
            String checkSql = "SELECT COUNT(*) FROM session_message " +
                    "WHERE session_id = ? AND role = ? AND content = ? " +
                    "AND is_deleted = false " +
                    "AND created_at > CURRENT_TIMESTAMP - INTERVAL '2 seconds'";
            Integer count = jdbcTemplate.queryForObject(checkSql, Integer.class,
                    conversationId, role, content);
            if (count != null && count > 0) {
                log.debug("Skip duplicate message for session {}: role={}", conversationId, role);
                continue;
            }

            String sql = "INSERT INTO session_message " +
                    "(session_id, agent_type, role, content, event_type, step_number) " +
                    "VALUES (?, 'love_app', ?, ?, 'chat_memory', 0)";
            jdbcTemplate.update(sql, conversationId, role, content);
        }
    }

    /**
     * 删除会话的全部消息（逻辑删除：is_deleted = true）
     */
    @Override
    public void deleteByConversationId(String conversationId) {
        String sql = "UPDATE session_message SET is_deleted = true WHERE session_id = ?";
        int rows = jdbcTemplate.update(sql, conversationId);
        log.info("Soft deleted {} messages for conversation: {}", rows, conversationId);
    }

    /**
     * 将 Spring AI Message 类型映射为 session_message.role 字段值
     */
    private String mapMessageTypeToRole(Message message) {
        if (message instanceof UserMessage) return "user";
        if (message instanceof AssistantMessage) return "assistant";
        if (message instanceof SystemMessage) return "system";
        return "user";
    }
}
