package com.ry.ryaiagent.service;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ConversationDigestTest {
    @Test
    void summarizesHistoricalExcerptsWithRoleAndUnicodeSafeLimit() {
        String text = "😀".repeat(160);
        var old = List.<Map<String, Object>>of(
                Map.of("role", "user", "content", "用 Java\n给出可复现的示例"),
                Map.of("role", "assistant", "content", text));
        String digest = ConversationDigest.summarize(old);
        assertTrue(digest.contains("用户｜用 Java 给出可复现的示例"));
        assertTrue(digest.endsWith("助手｜" + "😀".repeat(149) + "…"));
    }

    @Test
    void digestAndRecentMessagesShareTheSameBudget() {
        String digest = ConversationDigest.summarize(List.of(Map.of("role", "user", "content", "初始约束")));
        var context = SessionService.combineContext(List.of(Map.of("role", "user", "content", "新".repeat(14_000))), digest);
        assertEquals(2, context.size());
        assertEquals(digest, context.getFirst().getText());
        assertEquals(12_000, context.stream().map(Message::getText)
                .mapToInt(text -> text.codePointCount(0, text.length())).sum());
    }

    @Test
    void blankArchiveDoesNotAddAContextMessage() {
        assertEquals("", ConversationDigest.summarize(List.of(Map.of("role", "user", "content", "\n "))));
        assertTrue(SessionService.combineContext(List.of(), "").isEmpty());
    }
}
