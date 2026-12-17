package com.ry.ryaiagent.agent.router;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AgentRouterTest {
    @Test
    void honorsConfiguredModelAndAcceptsOnlyTheTag() {
        List<String> calls = new ArrayList<>();
        ChatModel model = prompt -> {
            calls.add(prompt.getOptions().getModel());
            return reply(" CODE ");
        };
        assertEquals("code", new AgentRouter(model, "primary", "fallback", 0.0, true).route("实现算法"));
        assertEquals(List.of("primary"), calls);
    }

    @Test
    void tripsPrimaryBreakerAndUsesFallback() {
        List<String> calls = new ArrayList<>();
        ChatModel model = prompt -> {
            String name = prompt.getOptions().getModel();
            calls.add(name);
            return reply("primary".equals(name) ? "maybe code or academic" : "academic");
        };
        var router = new AgentRouter(model, "primary", "backup", 0.0, true);
        for (int i = 0; i < 6; i++) assertEquals("academic", router.route("研究论文"));
        assertEquals(5, calls.stream().filter("primary"::equals).count());
        assertEquals(6, calls.stream().filter("backup"::equals).count());
    }

    @Test
    void fallsBackToGeneralWhenBothModelCallsFail() {
        ChatModel broken = prompt -> { throw new IllegalStateException("model unavailable"); };
        assertEquals("general", new AgentRouter(broken, "primary", "backup", 0.0, true).route("你好"));
    }

    private static ChatResponse reply(String tag) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(tag))));
    }
}
