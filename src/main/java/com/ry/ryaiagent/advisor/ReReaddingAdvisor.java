package com.ry.ryaiagent.advisor;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

/**
 * 自定义 Re2 Advisor
 * 可提高大型语言模型的推理能力
 */
public class ReReaddingAdvisor implements CallAdvisor, StreamAdvisor {

    /**
     * 执行请求前，改写 Prompt
     */
    private ChatClientRequest before(ChatClientRequest chatClientRequest) {
        // 新版本 API：从 messages 中获取用户消息
        String userText = getUserMessageText(chatClientRequest.prompt());

        // 添加上下文参数
        chatClientRequest.context().put("re2_input_query", userText);

        // 修改用户提示词
        String newUserText = """
            %s
            Read the question again: %s
            """.formatted(userText, userText);

        // 创建新的 Prompt（新版本 API）
        Prompt newPrompt = augmentUserMessage(chatClientRequest.prompt(), newUserText);

        return new ChatClientRequest(newPrompt, chatClientRequest.context());
    }

    /**
     * 从 Prompt 中获取用户消息文本（适配新版本 API）
     */
    private String getUserMessageText(Prompt prompt) {
        return prompt.getInstructions().stream()
                .filter(msg -> msg instanceof UserMessage)
                .map(msg -> ((UserMessage) msg).getText())
                .findFirst()
                .orElseThrow(() -> new RuntimeException("未找到用户消息"));
    }

    /**
     * 创建新的 Prompt 并替换用户消息（适配新版本 API）
     */
    private Prompt augmentUserMessage(Prompt originalPrompt, String newUserText) {
        // 获取原始消息列表
        java.util.List<Message> messages = originalPrompt.getInstructions();

        // 创建新的消息列表，替换用户消息
        java.util.List<Message> newMessages = messages.stream()
                .map(msg -> {
                    if (msg instanceof UserMessage) {
                        return new UserMessage(newUserText);
                    }
                    return msg;
                })
                .toList();

        // 创建新的 Prompt
        return new Prompt(newMessages);
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest chatClientRequest, CallAdvisorChain chain) {
        return chain.nextCall(this.before(chatClientRequest));
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest chatClientRequest, StreamAdvisorChain chain) {
        return chain.nextStream(this.before(chatClientRequest));
    }

    @Override
    public int getOrder() {
        return 0;
    }

    @Override
    public String getName() {
        return this.getClass().getSimpleName();
    }
}