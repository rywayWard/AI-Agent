package com.ry.ryaiagent.controller;


import com.ry.ryaiagent.agent.YuManus;
import com.ry.ryaiagent.app.LoveApp;
import com.ry.ryaiagent.service.SessionService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

@RestController
@RequestMapping("/ai")
@Slf4j
public class AiController {

    @Resource
    private LoveApp loveApp;

    @Resource
    private ToolCallback[] allTools;

    @Resource
    private ChatModel dashscopeChatModel;

    @Resource
    private YuManus yuManus;

    @Resource
    private SessionService sessionService;

    /**
     * 同步调用 AI 恋爱大师应用
     */
    @GetMapping("/love_app/chat/sync")
    public String doChatWithLoveAppSync(String message, String chatId) {
        return loveApp.doChat(message, chatId);
    }

    /**
     * SSE 流式调用 AI 恋爱大师应用（带消息持久化）
     */
    @GetMapping(value = "/love_app/chat/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> doChatWithLoveAppSSE(
            @RequestParam String message,
            @RequestParam(required = false) String chatId,
            @RequestParam(required = false) String sessionId) {
        log.info("LoveApp SSE chat: message='{}', chatId='{}', sessionId='{}'",
                message.substring(0, Math.min(50, message.length())), chatId, sessionId);

        // 用户消息即时落库
        String effectiveSessionId = sessionId != null ? sessionId : chatId;
        if (effectiveSessionId != null && !effectiveSessionId.isEmpty()) {
            try {
                sessionService.saveMessage(effectiveSessionId, "love_app", "user",
                        message, "user_message", 0);
            } catch (Exception e) {
                log.warn("Failed to save user message: {}", e.getMessage());
            }
        }

        // 累积完整 AI 回复
        StringBuilder fullResponse = new StringBuilder();

        return loveApp.doChatByStream(message, chatId)
                .doOnNext(chunk -> fullResponse.append(chunk))
                .doOnComplete(() -> {
                    // 流结束后一次性保存完整 AI 回复
                    if (effectiveSessionId != null && !effectiveSessionId.isEmpty() && fullResponse.length() > 0) {
                        try {
                            sessionService.saveMessage(effectiveSessionId, "love_app", "assistant",
                                    fullResponse.toString(), "answer", 0);
                        } catch (Exception e) {
                            log.warn("Failed to save assistant message: {}", e.getMessage());
                        }
                    }
                })
                .doOnError(err -> {
                    log.warn("SSE stream error, saving partial response: {}", err.getMessage());
                    if (effectiveSessionId != null && !effectiveSessionId.isEmpty() && fullResponse.length() > 0) {
                        try {
                            sessionService.saveMessage(effectiveSessionId, "love_app", "assistant",
                                    fullResponse.toString(), "answer_partial", 0);
                        } catch (Exception ignored) {}
                    }
                });
    }

    /**
     * SSE 流式调用 AI 恋爱大师应用（ServerSentEvent 格式）
     */
    @GetMapping(value = "/love_app/chat/server_sent_event")
    public Flux<ServerSentEvent<String>> doChatWithLoveAppServerSentEvent(
            @RequestParam String message,
            @RequestParam(required = false) String chatId,
            @RequestParam(required = false) String sessionId) {
        return doChatWithLoveAppSSE(message, chatId, sessionId)
                .map(chunk -> ServerSentEvent.<String>builder()
                        .data(chunk)
                        .build());
    }

    /**
     * SSE 流式调用 AI 恋爱大师应用（SseEmitter 方式）
     */
    @GetMapping(value = "/love_app/chat/sse_emitter")
    public SseEmitter doChatWithLoveAppServerSseEmitter(String message, String chatId) {
        SseEmitter sseEmitter = new SseEmitter(180000L);
        loveApp.doChatByStream(message, chatId)
                .subscribe(chunk -> {
                    try {
                        sseEmitter.send(chunk);
                    } catch (IOException e) {
                        sseEmitter.completeWithError(e);
                    }
                }, sseEmitter::completeWithError, sseEmitter::complete);
        return sseEmitter;
    }

    /**
     * 流式调用 Manus 超级智能体（SseEmitter 方式，兼容旧前端）
     */
    @GetMapping("/manus/chat")
    public SseEmitter doChatWithManus(String message) {
        SseEmitter sseEmitter = new SseEmitter(300000L);
        yuManus.runFlux(message)
                .subscribe(
                        data -> {
                            try {
                                sseEmitter.send(data);
                            } catch (Exception e) {
                                sseEmitter.completeWithError(e);
                            }
                        },
                        sseEmitter::completeWithError,
                        sseEmitter::complete
                );
        sseEmitter.onTimeout(() -> log.warn("Manus SSE connection timeout"));
        sseEmitter.onCompletion(() -> log.info("Manus SSE connection completed"));
        return sseEmitter;
    }
}
