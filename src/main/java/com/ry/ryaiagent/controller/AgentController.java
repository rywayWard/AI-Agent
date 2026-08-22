package com.ry.ryaiagent.controller;

import com.ry.ryaiagent.agent.academic.AcademicConfig;
import com.ry.ryaiagent.agent.academic.AcademicResearcherAgent;
import com.ry.ryaiagent.agent.code.CodeCraftsmanAgent;
import com.ry.ryaiagent.agent.code.CodeCraftsmanConfig;
import com.ry.ryaiagent.dto.AcademicRequest;
import com.ry.ryaiagent.dto.ChatSseRequest;
import com.ry.ryaiagent.dto.CodeRequest;
import com.ry.ryaiagent.dto.FileAttachmentDTO;
import com.ry.ryaiagent.rag.AcademicKnowledgeBase;
import com.ry.ryaiagent.security.SecurityErrorSanitizer;
import com.ry.ryaiagent.service.SessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.ry.ryaiagent.config.WorkspaceConfig;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Agent 统一控制器
 * 包含代码工匠 Agent 和学术研究员 Agent 的 SSE 流式接口
 */
@RestController
@RequestMapping("/agent")
@Tag(name = "Agent API", description = "智能体对话接口")
@Slf4j
public class AgentController {

    /**
     * SSE 事件流媒体类型（明确指定 UTF-8 编码，避免浏览器乱码）
     */
    private static final MediaType SSE_UTF8 = MediaType.valueOf("text/event-stream;charset=UTF-8");

    @Resource
    private CodeCraftsmanConfig codeCraftsmanConfig;

    @Qualifier("codeCraftsmanTools")
    @Resource
    private ToolCallback[] codeCraftsmanTools;

    @Qualifier("codeCraftsmanSystemPrompt")
    @Resource
    private String codeCraftsmanSystemPrompt;

    private final ObjectProvider<AcademicConfig> academicConfigProvider;

    private final ObjectProvider<ToolCallback[]> academicResearcherToolsProvider;

    private final ObjectProvider<String> academicResearcherSystemPromptProvider;

    private final ObjectProvider<AcademicKnowledgeBase> academicKnowledgeBaseProvider;

    private final SessionService sessionService;

    private final WorkspaceConfig workspaceConfig;

    public AgentController(
            @Qualifier("academicResearcherTools") ObjectProvider<ToolCallback[]> academicResearcherToolsProvider,
            @Qualifier("academicResearcherSystemPrompt") ObjectProvider<String> academicResearcherSystemPromptProvider,
            ObjectProvider<AcademicConfig> academicConfigProvider,
            ObjectProvider<AcademicKnowledgeBase> academicKnowledgeBaseProvider,
            SessionService sessionService,
            WorkspaceConfig workspaceConfig) {
        this.academicResearcherToolsProvider = academicResearcherToolsProvider;
        this.academicResearcherSystemPromptProvider = academicResearcherSystemPromptProvider;
        this.academicConfigProvider = academicConfigProvider;
        this.academicKnowledgeBaseProvider = academicKnowledgeBaseProvider;
        this.sessionService = sessionService;
        this.workspaceConfig = workspaceConfig;
    }

    @Resource
    private ChatModel dashscopeChatModel;

    @Value("${app.agent.sse-timeout:300000}")
    private long sseTimeout;

    /**
     * 文件上传接口
     */
    @Operation(summary = "上传代码文件", description = "上传代码文件到代码工匠工作目录（按 userId 隔离）")
    @PostMapping("/code/upload")
    public Map<String, Object> uploadFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "userId", required = false) String userId) {
        Map<String, Object> result = new HashMap<>();
        if (file.isEmpty()) {
            result.put("success", false);
            result.put("message", "文件为空");
            return result;
        }

        String fileName = file.getOriginalFilename();
        if (fileName == null || fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            result.put("success", false);
            result.put("message", "非法文件名");
            return result;
        }

        try {
            String userWorkspace = workspaceConfig.getUserWorkspacePath(userId, "code-craftsman");
            Path workspace = Paths.get(userWorkspace).toAbsolutePath().normalize();
            Files.createDirectories(workspace);
            Path dest = workspace.resolve(fileName);
            file.transferTo(dest.toFile());

            log.info("文件上传成功: userId={}, file={} -> {}", userId, fileName, dest);
            result.put("success", true);
            result.put("filePath", fileName);
            result.put("message", "上传成功");
            result.put("size", file.getSize());
            return result;
        } catch (IOException e) {
            log.error("文件上传失败: {}", e.getMessage());
            result.put("success", false);
            result.put("message", "上传失败: " + SecurityErrorSanitizer.sanitize(e.getMessage(), "文件写入异常"));
            return result;
        }
    }

    /**
     * 代码工匠 Agent SSE 流式接口（POST 方式）
     */
    @Operation(summary = "代码工匠对话（SSE流式）", description = "与代码工匠Agent进行对话，返回结构化SSE事件流")
    @PostMapping(value = "/code/chat", produces = "text/event-stream;charset=UTF-8")
    public Flux<String> chatWithCodeCraftsman(@RequestBody CodeRequest request) {
        log.info("Code Craftsman chat request: message='{}', chatId='{}'",
                request.getMessage() != null ? request.getMessage().substring(0, Math.min(50, request.getMessage().length())) : "null",
                request.getChatId());

        if (request.getMessage() == null || request.getMessage().trim().isEmpty()) {
            return Flux.just("{\"type\":\"error\",\"content\":\"Message cannot be empty\",\"step\":0}");
        }

        // 用户消息即时落库
        String sessionId = request.getChatId();
        if (sessionId != null && !sessionId.isEmpty()) {
            try {
                sessionService.saveMessage(sessionId, "code_craftsman", "user",
                        request.getMessage(), "user_message", 0);
            } catch (Exception e) {
                log.warn("Failed to save user message: {}", e.getMessage());
            }
        }

        // 从 session 获取 userId，动态创建用户专属工具集
        String userId = resolveUserId(sessionId);
        ToolCallback[] userTools = codeCraftsmanConfig.createUserTools(userId);

        CodeCraftsmanAgent agent = codeCraftsmanConfig.createCodeCraftsmanAgent(
                userTools, dashscopeChatModel, codeCraftsmanSystemPrompt
        );

        // 加载数据库历史消息，注入 Agent 上下文（跨轮对话记忆）
        loadHistoryMessages(agent, sessionId);

        // 累积完整 AI 回复，流结束后一次性落库
        StringBuilder fullResponse = new StringBuilder();
        AtomicReference<Integer> lastStep = new AtomicReference<>(0);

        return agent.runFlux(request.getMessage())
                .doOnNext(data -> {
                    try {
                        // 尝试解析 JSON 提取 answer 内容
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
                    // 流结束后一次性保存完整 AI 回复
                    if (sessionId != null && !sessionId.isEmpty() && fullResponse.length() > 0) {
                        try {
                            sessionService.saveMessage(sessionId, "code_craftsman", "assistant",
                                    fullResponse.toString(), "answer", lastStep.get());
                        } catch (Exception e) {
                            log.warn("Failed to save assistant message: {}", e.getMessage());
                        }
                    }
                })
                .doOnError(err -> {
                    log.warn("SSE stream error, saving partial response: {}", err.getMessage());
                    if (sessionId != null && !sessionId.isEmpty() && fullResponse.length() > 0) {
                        try {
                            sessionService.saveMessage(sessionId, "code_craftsman", "assistant",
                                    fullResponse.toString(), "answer_partial", lastStep.get());
                        } catch (Exception ignored) {}
                    }
                });
    }

    /**
     * 代码工匠 Agent SSE 流式接口（POST 方式，支持 attachments 附件）
     */
    @Operation(summary = "代码工匠对话（POST SSE，支持附件）", description = "POST方式 + JSON body，支持附件元数据透传")
    @PostMapping(value = "/code/chat/sse", produces = "text/event-stream;charset=UTF-8")
    public Flux<ServerSentEvent<String>> chatWithCodeCraftsmanSsePost(@RequestBody ChatSseRequest request) {
        String message = request.getMessage();
        String sessionId = request.getSessionId();
        List<FileAttachmentDTO> attachments = request.getAttachments();

        log.info("Code Craftsman POST SSE: message='{}', sessionId='{}', attachments={}",
                message != null ? message.substring(0, Math.min(50, message.length())) : "null",
                sessionId,
                attachments != null ? attachments.size() : 0);

        if (message == null || message.trim().isEmpty()) {
            return Flux.just(ServerSentEvent.<String>builder()
                    .event("error")
                    .data("{\"type\":\"error\",\"content\":\"Message cannot be empty\",\"step\":0}")
                    .build());
        }

        String enrichedMessage = buildMessageWithAttachments(message, attachments, sessionId);
        return chatWithCodeCraftsmanSseInternal(enrichedMessage, sessionId);
    }

    /**
     * 代码工匠 Agent SSE 流式接口（GET 方式，兼容前端 EventSource）
     */
    @Operation(summary = "代码工匠对话（GET SSE流式）", description = "GET方式与代码工匠Agent对话，返回标准SSE事件流")
    @GetMapping(value = "/code/chat/sse", produces = "text/event-stream;charset=UTF-8")
    public Flux<ServerSentEvent<String>> chatWithCodeCraftsmanSse(
            @RequestParam String message,
            @RequestParam(required = false) String sessionId) {
        log.info("Code Craftsman SSE chat request: message='{}'",
                message.substring(0, Math.min(50, message.length())));

        if (message == null || message.trim().isEmpty()) {
            return Flux.just(ServerSentEvent.<String>builder()
                    .event("error")
                    .data("{\"type\":\"error\",\"content\":\"Message cannot be empty\",\"step\":0}")
                    .build());
        }

        return chatWithCodeCraftsmanSseInternal(message, sessionId);
    }

    /**
     * 代码工匠 Agent SSE 内部方法（GET/POST 共用逻辑）
     */
    private Flux<ServerSentEvent<String>> chatWithCodeCraftsmanSseInternal(String message, String sessionId) {
        // 用户消息即时落库
        if (sessionId != null && !sessionId.isEmpty()) {
            try {
                sessionService.saveMessage(sessionId, "code_craftsman", "user",
                        message, "user_message", 0);
            } catch (Exception e) {
                log.warn("Failed to save user message: {}", e.getMessage());
            }
        }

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
                    log.info("CodeCraftsman SSE connection cancelled by client, setting agent cancelled flag");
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
     * 代码工匠 Agent SSE 流式接口（SseEmitter 方式，兼容旧版前端）
     */
    @Operation(summary = "代码工匠对话（SseEmitter）", description = "SseEmitter方式与代码工匠Agent对话，兼容旧版前端")
    @GetMapping(value = "/code/chat/emitter")
    public SseEmitter chatWithCodeCraftsmanEmitter(@RequestParam String message) {
        log.info("Code Craftsman Emitter chat request: message='{}'",
                message.substring(0, Math.min(50, message.length())));

        SseEmitter sseEmitter = new SseEmitter(sseTimeout);

        // 兼容 SseEmitter 接口（无 sessionId），使用 default 用户
        String userId = WorkspaceConfig.DEFAULT_USER_ID;
        ToolCallback[] userTools = codeCraftsmanConfig.createUserTools(userId);

        CodeCraftsmanAgent agent = codeCraftsmanConfig.createCodeCraftsmanAgent(
                userTools, dashscopeChatModel, codeCraftsmanSystemPrompt
        );

        agent.runFlux(message)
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

        sseEmitter.onTimeout(() -> log.warn("CodeCraftsman SSE connection timeout"));
        sseEmitter.onCompletion(() -> log.info("CodeCraftsman SSE connection completed"));

        return sseEmitter;
    }

    // ==================== 学术研究员 Agent 接口 ====================

    /**
     * 学术研究员 Agent SSE 流式接口（POST 方式）
     */
    @Operation(summary = "学术研究员对话（SSE流式）", description = "与学术研究员Agent进行对话，返回结构化SSE事件流")
    @PostMapping(value = "/academic/chat", produces = "text/event-stream;charset=UTF-8")
    public Flux<String> chatWithAcademicResearcher(@RequestBody AcademicRequest request) {
        log.info("Academic Researcher chat request: message='{}', chatId='{}', pdfFilePath='{}'",
                request.getMessage() != null ? request.getMessage().substring(0, Math.min(50, request.getMessage().length())) : "null",
                request.getChatId(),
                request.getPdfFilePath());

        if (request.getMessage() == null || request.getMessage().trim().isEmpty()) {
            return Flux.just("{\"type\":\"error\",\"content\":\"Message cannot be empty\",\"step\":0}");
        }

        // 用户消息即时落库
        String sessionId = request.getChatId();
        if (sessionId != null && !sessionId.isEmpty()) {
            try {
                sessionService.saveMessage(sessionId, "academic_researcher", "user",
                        request.getMessage(), "user_message", 0);
            } catch (Exception e) {
                log.warn("Failed to save user message: {}", e.getMessage());
            }
        }

        // 如果用户上传了 PDF，自动解析并入库
        String userPrompt = request.getMessage();
        if (request.getPdfFilePath() != null && !request.getPdfFilePath().isEmpty()) {
            userPrompt = "[用户已上传论文: " + request.getPdfFilePath() + "]\n\n" + userPrompt;
        }

        try {
            AcademicResearcherAgent agent = academicConfigProvider.getObject().createAcademicResearcherAgent(
                    academicResearcherToolsProvider.getObject(), dashscopeChatModel, academicResearcherSystemPromptProvider.getObject()
            );

            // 加载数据库历史消息，注入 Agent 上下文（跨轮对话记忆）
            loadHistoryMessages(agent, sessionId);

            // 累积完整 AI 回复
            StringBuilder fullResponse = new StringBuilder();
            AtomicReference<Integer> lastStep = new AtomicReference<>(0);

            return agent.runFlux(userPrompt)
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
                    });
        } catch (Exception e) {
            log.error("Failed to create Academic Researcher Agent: {}", e.getMessage());
            return Flux.just("{\"type\":\"error\",\"content\":\"学术研究员服务暂不可用\",\"step\":0}");
        }
    }

    /**
     * 学术研究员 Agent SSE 流式接口（POST 方式，支持 attachments 附件）
     * <p>
     * 前端用 POST + JSON body 携带 attachments（filePath/sourceName），后端把附件提示 prepend 到 message，
     * 然后复用 GET 的 chatWithAcademicResearcherSseInternal 逻辑。
     */
    @Operation(summary = "学术研究员对话（POST SSE，支持附件）", description = "POST方式 + JSON body，支持 PDF 附件元数据透传")
    @PostMapping(value = "/academic/chat/sse", produces = "text/event-stream;charset=UTF-8")
    public Flux<ServerSentEvent<String>> chatWithAcademicResearcherSsePost(@RequestBody ChatSseRequest request) {
        String message = request.getMessage();
        String sessionId = request.getSessionId();
        List<FileAttachmentDTO> attachments = request.getAttachments();

        log.info("Academic Researcher POST SSE: message='{}', sessionId='{}', attachments={}",
                message != null ? message.substring(0, Math.min(50, message.length())) : "null",
                sessionId,
                attachments != null ? attachments.size() : 0);

        if (message == null || message.trim().isEmpty()) {
            return Flux.just(ServerSentEvent.<String>builder()
                    .event("error")
                    .data("{\"type\":\"error\",\"content\":\"Message cannot be empty\",\"step\":0}")
                    .build());
        }

        String enrichedMessage = buildMessageWithAttachments(message, attachments, sessionId);
        return chatWithAcademicResearcherSseInternal(enrichedMessage, sessionId);
    }

    /**
     * 学术研究员 Agent SSE 流式接口（GET 方式，兼容前端 EventSource）
     */
    @Operation(summary = "学术研究员对话（GET SSE流式）", description = "GET 方式与学术研究员对话，返回标准 SSE 事件流")
    @GetMapping(value = "/academic/chat/sse", produces = "text/event-stream;charset=UTF-8")
    public Flux<ServerSentEvent<String>> chatWithAcademicResearcherSse(
            @RequestParam String message,
            @RequestParam(required = false) String sessionId) {
        log.info("Academic Researcher SSE chat request: message='{}'",
                message.substring(0, Math.min(50, message.length())));

        if (message == null || message.trim().isEmpty()) {
            return Flux.just(ServerSentEvent.<String>builder()
                    .event("error")
                    .data("{\"type\":\"error\",\"content\":\"Message cannot be empty\",\"step\":0}")
                    .build());
        }

        return chatWithAcademicResearcherSseInternal(message, sessionId);
    }

    /**
     * 学术研究员 Agent SSE 内部方法（GET/POST 共用逻辑）
     */
    private Flux<ServerSentEvent<String>> chatWithAcademicResearcherSseInternal(String message, String sessionId) {
        // 用户消息即时落库
        if (sessionId != null && !sessionId.isEmpty()) {
            try {
                sessionService.saveMessage(sessionId, "academic_researcher", "user",
                        message, "user_message", 0);
            } catch (Exception e) {
                log.warn("Failed to save user message: {}", e.getMessage());
            }
        }

        try {
            AcademicResearcherAgent agent = academicConfigProvider.getObject().createAcademicResearcherAgent(
                    academicResearcherToolsProvider.getObject(), dashscopeChatModel, academicResearcherSystemPromptProvider.getObject()
            );

            // 加载数据库历史消息，注入 Agent 上下文（跨轮对话记忆）
            loadHistoryMessages(agent, sessionId);

            // 累积完整 AI 回复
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
                        log.info("AcademicResearcher SSE connection cancelled by client, setting agent cancelled flag");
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
     * 学术研究员 Agent SSE 流式接口（SseEmitter 方式）
     */
    @Operation(summary = "学术研究员对话（SseEmitter）", description = "SseEmitter方式与学术研究员Agent对话")
    @GetMapping(value = "/academic/chat/emitter")
    public SseEmitter chatWithAcademicResearcherEmitter(@RequestParam String message) {
        log.info("Academic Researcher Emitter chat request: message='{}'",
                message.substring(0, Math.min(50, message.length())));

        SseEmitter sseEmitter = new SseEmitter(sseTimeout);

        try {
            AcademicResearcherAgent agent = academicConfigProvider.getObject().createAcademicResearcherAgent(
                    academicResearcherToolsProvider.getObject(), dashscopeChatModel, academicResearcherSystemPromptProvider.getObject()
            );

            agent.runFlux(message)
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
        } catch (Exception e) {
            log.error("Failed to create Academic Researcher Agent: {}", e.getMessage());
            try {
                sseEmitter.send("{\"type\":\"error\",\"content\":\"学术研究员服务暂不可用\"}");
            } catch (Exception ignored) {}
            sseEmitter.complete();
        }

        sseEmitter.onTimeout(() -> log.warn("AcademicResearcher SSE connection timeout"));
        sseEmitter.onCompletion(() -> log.info("AcademicResearcher SSE connection completed"));

        return sseEmitter;
    }

    /**
     * 学术论文 PDF 上传接口
     */
    @Operation(summary = "上传学术论文PDF", description = "上传学术论文PDF到工作目录（按 userId 隔离），自动解析并入库到知识库")
    @PostMapping("/academic/upload")
    public Map<String, Object> uploadAcademicPDF(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "userId", required = false) String userId) {
        Map<String, Object> result = new HashMap<>();
        if (file.isEmpty()) {
            result.put("success", false);
            result.put("message", "文件为空");
            return result;
        }

        String fileName = file.getOriginalFilename();
        if (fileName == null || fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            result.put("success", false);
            result.put("message", "非法文件名");
            return result;
        }
        if (!fileName.toLowerCase().endsWith(".pdf")) {
            result.put("success", false);
            result.put("message", "仅支持 PDF 文件上传");
            return result;
        }

        try {
            String userWorkspace = workspaceConfig.getUserWorkspacePath(userId, "academic-researcher");
            Path workspace = Paths.get(userWorkspace, "papers").toAbsolutePath().normalize();
            Files.createDirectories(workspace);
            Path dest = workspace.resolve(fileName);
            file.transferTo(dest.toFile());

            log.info("学术论文上传成功: userId={}, file={} -> {}", userId, fileName, dest);

            result.put("success", true);
            result.put("filePath", "papers/" + fileName);
            result.put("message", "上传成功");
            result.put("size", file.getSize());
            return result;

        } catch (IOException e) {
            log.error("学术论文上传失败: {}", e.getMessage());
            result.put("success", false);
            result.put("message", "上传失败: " + SecurityErrorSanitizer.sanitize(e.getMessage(), "文件写入异常"));
            return result;
        }
    }

    /**
     * 学术知识库统计接口
     */
    @Operation(summary = "学术知识库统计", description = "获取学术知识库的文档数量和论文数量统计")
    @GetMapping("/academic/stats")
    public Map<String, Object> getAcademicStats() {
        try {
            AcademicKnowledgeBase kb = academicKnowledgeBaseProvider.getIfAvailable();
            if (kb != null) {
                return kb.getStats();
            }
            Map<String, Object> result = new HashMap<>();
            result.put("error", "Academic Knowledge Base not available");
            return result;
        } catch (Exception e) {
            log.warn("Failed to get academic stats: {}", e.getMessage());
            Map<String, Object> result = new HashMap<>();
            result.put("error", "Database connection failed");
            return result;
        }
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
            log.info("Loaded {} history messages for session: {}", loaded, sessionId);
        } catch (Exception e) {
            log.warn("Failed to load history messages for session {}: {}", sessionId, e.getMessage());
        }
    }

    /**
     * 从 sessionId 解析 userId
     * 优先从 session 表查，查不到或为 null 时 fallback 为 "default"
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
