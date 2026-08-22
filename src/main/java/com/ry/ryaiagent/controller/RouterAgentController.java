package com.ry.ryaiagent.controller;

import com.ry.ryaiagent.agent.academic.AcademicConfig;
import com.ry.ryaiagent.agent.academic.AcademicResearcherAgent;
import com.ry.ryaiagent.agent.code.CodeCraftsmanAgent;
import com.ry.ryaiagent.agent.code.CodeCraftsmanConfig;
import com.ry.ryaiagent.agent.router.AgentOrchestrator;
import com.ry.ryaiagent.agent.router.AgentRouter;
import com.ry.ryaiagent.security.SecurityErrorSanitizer;
import com.ry.ryaiagent.app.LoveApp;
import com.ry.ryaiagent.config.WorkspaceConfig;
import com.ry.ryaiagent.dto.ChatSseRequest;
import com.ry.ryaiagent.dto.FileAttachmentDTO;
import com.ry.ryaiagent.service.SessionService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 路由 Agent 控制器
 * 智能助手入口：自动识别用户意图，路由到对应专家 Agent
 * SSE 流透传原有 Agent 输出全部事件，开头增加 meta 事件标记路由来源
 */
@RestController
@RequestMapping("/router")
@Slf4j
public class RouterAgentController {

    private final AgentRouter agentRouter;
    private final SessionService sessionService;
    private final AgentOrchestrator agentOrchestrator;

    @Resource
    private ChatModel dashscopeChatModel;

    @Resource
    private CodeCraftsmanConfig codeCraftsmanConfig;

    @Qualifier("codeCraftsmanSystemPrompt")
    @Resource
    private String codeCraftsmanSystemPrompt;

    private final ObjectProvider<AcademicConfig> academicConfigProvider;
    private final ObjectProvider<ToolCallback[]> academicResearcherToolsProvider;
    private final ObjectProvider<String> academicResearcherSystemPromptProvider;

    @Resource
    private LoveApp loveApp;

    public RouterAgentController(
            AgentRouter agentRouter,
            SessionService sessionService,
            AgentOrchestrator agentOrchestrator,
            @Qualifier("academicResearcherTools") ObjectProvider<ToolCallback[]> academicResearcherToolsProvider,
            @Qualifier("academicResearcherSystemPrompt") ObjectProvider<String> academicResearcherSystemPromptProvider,
            ObjectProvider<AcademicConfig> academicConfigProvider) {
        this.agentRouter = agentRouter;
        this.sessionService = sessionService;
        this.agentOrchestrator = agentOrchestrator;
        this.academicResearcherToolsProvider = academicResearcherToolsProvider;
        this.academicResearcherSystemPromptProvider = academicResearcherSystemPromptProvider;
        this.academicConfigProvider = academicConfigProvider;
    }

    /**
     * 路由标签 → 专家名称映射
     */
    private static final String LABEL_CODE = "代码工匠";
    private static final String LABEL_ACADEMIC = "学术研究员";
    private static final String LABEL_LOVE = "恋爱大师";
    private static final String LABEL_GENERAL = "通用助手";

    /**
     * POST /api/router/chat/sse
     * 智能助手入口（POST 方式，支持 attachments 附件）
     */
    @PostMapping(value = "/chat/sse", produces = "text/event-stream;charset=UTF-8")
    public Flux<ServerSentEvent<String>> routerChatSsePost(@RequestBody ChatSseRequest request) {
        String message = request.getMessage();
        String sessionId = request.getSessionId();
        List<FileAttachmentDTO> attachments = request.getAttachments();

        log.info("Router Agent POST SSE chat request: message='{}', sessionId='{}', attachments={}",
                message != null ? message.substring(0, Math.min(50, message.length())) : "null",
                sessionId,
                attachments != null ? attachments.size() : 0);

        if (message == null || message.trim().isEmpty()) {
            return Flux.just(ServerSentEvent.<String>builder()
                    .event("error")
                    .data("{\"type\":\"error\",\"content\":\"Message cannot be empty\",\"step\":0}")
                    .build());
        }

        // 构建带附件提示的用户消息
        String enrichedMessage = buildMessageWithAttachments(message, attachments, sessionId);

        // 复用 GET 路由逻辑
        return routerChatSseInternal(enrichedMessage, sessionId);
    }

    /**
     * GET /api/router/chat/sse
     * 智能助手入口：自动路由到对应专家 Agent
     */
    @GetMapping(value = "/chat/sse", produces = "text/event-stream;charset=UTF-8")
    public Flux<ServerSentEvent<String>> routerChatSse(
            @RequestParam String message,
            @RequestParam(required = false) String sessionId) {

        log.info("Router Agent SSE chat request: message='{}'",
                message.substring(0, Math.min(50, message.length())));

        if (message == null || message.trim().isEmpty()) {
            return Flux.just(ServerSentEvent.<String>builder()
                    .event("error")
                    .data("{\"type\":\"error\",\"content\":\"Message cannot be empty\",\"step\":0}")
                    .build());
        }

        return routerChatSseInternal(message, sessionId);
    }

    /**
     * 统一内部路由方法（GET/POST 共用）
     */
    private Flux<ServerSentEvent<String>> routerChatSseInternal(String message, String sessionId) {

        log.info("Router internal: routing message='{}'",
                message.substring(0, Math.min(30, message.length())));

        // ① 意图识别
        String routeTag = agentRouter.route(message);
        log.info("Router decision: routeTag='{}' for message='{}'", routeTag,
                message.substring(0, Math.min(30, message.length())));

        // ② 确定路由来源标签
        String sourceLabel;
        String agentType;
        switch (routeTag) {
            case "code":
                sourceLabel = LABEL_CODE;
                agentType = "code_craftsman";
                break;
            case "academic":
                sourceLabel = LABEL_ACADEMIC;
                agentType = "academic_researcher";
                break;
            case "love":
                sourceLabel = LABEL_LOVE;
                agentType = "love_app";
                break;
            case "code+academic":
                sourceLabel = "学术研究员+代码工匠";
                agentType = "collaboration";
                break;
            default:
                sourceLabel = LABEL_GENERAL;
                agentType = "yu_manus";
                break;
        }

        // ③ 用户消息即时落库
        if (sessionId != null && !sessionId.isEmpty()) {
            try {
                sessionService.saveMessage(sessionId, agentType, "user",
                        message, "user_message", 0);
            } catch (Exception e) {
                log.warn("Failed to save user message: {}", e.getMessage());
            }
        }

        // ④ 构造 meta 事件（SSE 流开头，标记路由来源）
        String metaEvent = "{\"type\":\"meta\",\"source\":\"" + routeTag + "\",\"label\":\"" + sourceLabel + "\"}";
        Flux<ServerSentEvent<String>> metaFlux = Flux.just(
                ServerSentEvent.<String>builder()
                        .event("message")
                        .data(metaEvent)
                        .build()
        );

        // ⑤ switch 分发到对应专家 Agent
        Flux<ServerSentEvent<String>> agentFlux;
        switch (routeTag) {
            case "code":
                agentFlux = routeToCodeCraftsman(message, sessionId);
                break;
            case "academic":
                agentFlux = routeToAcademicResearcher(message, sessionId);
                break;
            case "love":
                agentFlux = routeToLoveApp(message, sessionId);
                break;
            case "code+academic":
                agentFlux = routeToCollaboration(message, sessionId);
                break;
            default:
                agentFlux = routeToGeneral(message, sessionId);
                break;
        }

        // ⑥ 合并：meta 事件 + 专家 Agent 事件流
        return Flux.concat(metaFlux, agentFlux);
    }

    /**
     * 路由到代码工匠
     */
    private Flux<ServerSentEvent<String>> routeToCodeCraftsman(String message, String sessionId) {
        // 从 session 获取 userId，动态创建用户专属工具集
        String userId = resolveUserId(sessionId);
        ToolCallback[] userTools = codeCraftsmanConfig.createUserTools(userId);

        CodeCraftsmanAgent agent = codeCraftsmanConfig.createCodeCraftsmanAgent(
                userTools, dashscopeChatModel, codeCraftsmanSystemPrompt
        );

        // 加载数据库历史消息，注入 Agent 上下文（跨轮对话记忆）
        loadHistoryMessages(agent, sessionId);

        StringBuilder fullResponse = new StringBuilder();
        AtomicReference<Integer> lastStep = new AtomicReference<>(0);

        return agent.runFlux(message)
                .doOnNext(data -> {
                    try {
                        if (data.contains("\"type\":\"answer\"") || data.contains("\"type\": \"answer\"")) {
                            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                            try {
                                var node = mapper.readTree(data);
                                if (node.has("content")) {
                                    fullResponse.append(node.get("content").asText());
                                }
                                if (node.has("step")) {
                                    lastStep.set(node.get("step").asInt());
                                }
                            } catch (Exception ignored) {}
                        }
                    } catch (Exception ignored) {}
                })
                .doOnComplete(() -> {
                    if (sessionId != null && !sessionId.isEmpty() && fullResponse.length() > 0) {
                        try {
                            sessionService.saveMessage(sessionId, "code_craftsman", "assistant",
                                    fullResponse.toString(), "answer", lastStep.get());
                        } catch (Exception e) {
                            log.warn("Failed to save assistant message: {}", e.getMessage());
                        }
                    }
                })
                .doOnCancel(() -> {
                    log.info("Router→CodeCraftsman SSE cancelled by client");
                    agent.setCancelled(true);
                    if (sessionId != null && !sessionId.isEmpty() && fullResponse.length() > 0) {
                        try {
                            sessionService.saveMessage(sessionId, "code_craftsman", "assistant",
                                    fullResponse.toString(), "answer_partial", lastStep.get());
                        } catch (Exception ignored) {}
                    }
                })
                .map(data -> ServerSentEvent.<String>builder()
                        .event("message")
                        .data(data)
                        .build());
    }

    /**
     * 路由到学术研究员
     */
    private Flux<ServerSentEvent<String>> routeToAcademicResearcher(String message, String sessionId) {
        try {
            AcademicResearcherAgent agent = academicConfigProvider.getObject().createAcademicResearcherAgent(
                    academicResearcherToolsProvider.getObject(), dashscopeChatModel, academicResearcherSystemPromptProvider.getObject()
            );

            // 加载数据库历史消息，注入 Agent 上下文（跨轮对话记忆）
            loadHistoryMessages(agent, sessionId);

            StringBuilder fullResponse = new StringBuilder();
            AtomicReference<Integer> lastStep = new AtomicReference<>(0);

            return agent.runFlux(message)
                    .doOnNext(data -> {
                        try {
                            if (data.contains("\"type\":\"answer\"") || data.contains("\"type\": \"answer\"")) {
                                com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                                try {
                                    var node = mapper.readTree(data);
                                    if (node.has("content")) {
                                        fullResponse.append(node.get("content").asText());
                                    }
                                    if (node.has("step")) {
                                        lastStep.set(node.get("step").asInt());
                                    }
                                } catch (Exception ignored) {}
                            }
                        } catch (Exception ignored) {}
                    })
                    .doOnComplete(() -> {
                        if (sessionId != null && !sessionId.isEmpty() && fullResponse.length() > 0) {
                            try {
                                sessionService.saveMessage(sessionId, "academic_researcher", "assistant",
                                        fullResponse.toString(), "answer", lastStep.get());
                            } catch (Exception e) {
                                log.warn("Failed to save assistant message: {}", e.getMessage());
                            }
                        }
                    })
                    .doOnCancel(() -> {
                        log.info("Router→AcademicResearcher SSE cancelled by client");
                        agent.setCancelled(true);
                        if (sessionId != null && !sessionId.isEmpty() && fullResponse.length() > 0) {
                            try {
                                sessionService.saveMessage(sessionId, "academic_researcher", "assistant",
                                        fullResponse.toString(), "answer_partial", lastStep.get());
                            } catch (Exception ignored) {}
                        }
                    })
                    .map(data -> ServerSentEvent.<String>builder()
                            .event("message")
                            .data(data)
                            .build());
        } catch (Exception e) {
            log.error("Failed to create Academic Researcher Agent: {}", e.getMessage());
            return Flux.just(ServerSentEvent.<String>builder()
                    .event("error")
                    .data("{\"type\":\"error\",\"content\":\"学术研究员服务暂不可用\"}")
                    .build());
        }
    }

    /**
     * 路由到恋爱大师（纯文本流式，需要包装成 SSE JSON 事件）
     */
    private Flux<ServerSentEvent<String>> routeToLoveApp(String message, String sessionId) {
        StringBuilder fullResponse = new StringBuilder();

        return loveApp.doChatByStream(message, sessionId)
                .doOnNext(chunk -> fullResponse.append(chunk))
                .doOnComplete(() -> {
                    if (sessionId != null && !sessionId.isEmpty() && fullResponse.length() > 0) {
                        try {
                            sessionService.saveMessage(sessionId, "love_app", "assistant",
                                    fullResponse.toString(), "answer", 0);
                        } catch (Exception e) {
                            log.warn("Failed to save assistant message: {}", e.getMessage());
                        }
                    }
                })
                // 恋爱大师是纯文本流，需要包装成统一的 JSON 事件格式
                .map(chunk -> {
                    // 纯文本直接作为 answer 事件推送
                    String jsonEvent = "{\"type\":\"answer\",\"content\":" + escapeJson(chunk) + ",\"step\":0}";
                    return ServerSentEvent.<String>builder()
                            .event("message")
                            .data(jsonEvent)
                            .build();
                })
                // 流结束后追加 done 事件
                .concatWith(Flux.just(
                        ServerSentEvent.<String>builder()
                                .event("message")
                                .data("{\"type\":\"done\",\"content\":\"Love app completed\",\"step\":0}")
                                .build()
                ));
    }

    /**
     * 路由到多 Agent 协作（学术研究员 → 代码工匠 串行）
     */
    private Flux<ServerSentEvent<String>> routeToCollaboration(String message, String sessionId) {
        return agentOrchestrator.collaborate(message, sessionId, List.of("academic", "code"));
    }

    /**
     * 路由到通用兜底（YuManusAgent）
     * 委托 AgentOrchestrator 统一创建 per-request 实例，输出带 agent_source 的 SSE 事件
     */
    private Flux<ServerSentEvent<String>> routeToGeneral(String message, String sessionId) {
        return agentOrchestrator.routeToGeneral(message, sessionId);
    }

    /**
     * JSON 字符串转义（用于拼接 JSON 事件）
     */
    private String escapeJson(String text) {
        if (text == null) return "\"\"";
        return "\"" + text
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t")
                + "\"";
    }

    // ────────────────────── 历史消息加载辅助方法 ──────────────────────

    /**
     * 从数据库加载历史消息，转换为 Spring AI Message 列表，注入 Agent 的 messageList
     * <p>
     * 只加载 user/assistant 角色的消息（用于对话上下文记忆），
     * 排除 tool/tool_result 等中间过程消息。
     */
    private void loadHistoryMessages(com.ry.ryaiagent.agent.BaseAgent agent, String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) return;
        try {
            List<Map<String, Object>> historyRows = sessionService.getSessionMessages(sessionId);
            if (historyRows == null || historyRows.isEmpty()) return;

            int loaded = 0;
            for (Map<String, Object> row : historyRows) {
                String role = (String) row.get("role");
                String content = (String) row.get("content");
                String eventType = (String) row.get("event_type");

                // 只加载 user/assistant 的 answer/user_message 类型，跳过中间过程
                if (!"user".equals(role) && !"assistant".equals(role)) continue;
                if ("assistant".equals(role) && !"answer".equals(eventType)) continue;

                if (content == null || content.isBlank()) continue;

                Message msg = "user".equals(role)
                        ? new UserMessage(content)
                        : new AssistantMessage(content);
                agent.getMessageList().add(msg);
                loaded++;
            }
            log.info("Router: Loaded {} history messages for session: {}", loaded, sessionId);
        } catch (Exception e) {
            log.warn("Router: Failed to load history messages for session {}: {}", sessionId, e.getMessage());
        }
    }

    /**
     * 从 sessionId 解析 userId
     */
    private String resolveUserId(String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) {
            return WorkspaceConfig.DEFAULT_USER_ID;
        }
        try {
            String userId = sessionService.getUserIdBySessionId(sessionId);
            return (userId != null && !userId.isBlank()) ? userId : WorkspaceConfig.DEFAULT_USER_ID;
        } catch (Exception e) {
            log.warn("Failed to resolve userId for session {}: {}", sessionId, e.getMessage());
            return WorkspaceConfig.DEFAULT_USER_ID;
        }
    }

    /**
     * 构建带附件提示的用户消息
     * 当存在 PDF 附件时，提示 Agent 优先调用 parsePdfText → storePdfToVector 流程
     */
    private String buildMessageWithAttachments(String message, List<FileAttachmentDTO> attachments, String sessionId) {
        if (attachments == null || attachments.isEmpty()) {
            return message;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("[用户已上传以下PDF文档，请优先执行解析入库流程：parsePdfText(filePath) → storePdfToVector(documentText, sourceName, sessionId)]\n\n");

        for (FileAttachmentDTO att : attachments) {
            sb.append("- 文件名: ").append(att.getSourceName())
              .append(" | 服务器路径: ").append(att.getFilePath()).append("\n");
        }

        sb.append("\n当前会话 sessionId: ").append(sessionId != null ? sessionId : "unknown");
        sb.append("\n\n用户问题: ").append(message);

        return sb.toString();
    }
}
