package com.ry.ryaiagent.service;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AgentContextWindowTest {
    @Test
    void keepsRecentContiguousHistoryAndRestoresChronologicalOrder() {
        var rows = List.<Map<String, Object>>of(
                Map.of("role", "assistant", "content", "回答"),
                Map.of("role", "user", "content", "问题"),
                Map.of("role", "assistant", "content", "更早内容"));
        assertEquals(List.of("问题", "回答"),
                SessionService.contextWindow(rows, 5).stream().map(Message::getText).toList());
    }

    @Test
    void truncatesOversizedNewestMessageAtUnicodeBoundary() {
        var rows = List.<Map<String, Object>>of(Map.of("role", "user", "content", "😀汉abc"));
        assertEquals("😀汉…", SessionService.contextWindow(rows, 3).getFirst().getText());
    }
}
