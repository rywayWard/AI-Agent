package com.ry.ryaiagent.advisor;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import reactor.core.publisher.Flux;
import org.springframework.ai.chat.client.ChatClientRequest;
import java.util.Set;

@Slf4j
public class SensitiveWordAdvisor implements CallAdvisor, StreamAdvisor {

    private static final Set<String> SENSITIVE_WORD_SET = Set.of(
            "暴力", "赌博", "色情", "骂人", "诈骗", "违法"
    );

    @Override
    public String getName() {
        return this.getClass().getSimpleName();
    }

    @Override
    public int getOrder() {
        return 10;
    }

    private ChatClientRequest before(ChatClientRequest request) {
        // ✅ 局部版正确获取用户输入
        String content = request.prompt().toString();

        for (String word : SENSITIVE_WORD_SET) {
            if (content.contains(word)) {
                log.warn("检测到违禁词：{}", word);
                throw new RuntimeException("输入包含违规内容【" + word + "】，请重新输入！");
            }
        }
        return request;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        request = before(request);
        return chain.nextCall(request);
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        request = before(request);
        return chain.nextStream(request);
    }
}