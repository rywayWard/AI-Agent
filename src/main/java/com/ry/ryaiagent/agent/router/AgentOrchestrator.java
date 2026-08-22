package com.ry.ryaiagent.agent.router;

import com.ry.ryaiagent.agent.BaseAgent;
import com.ry.ryaiagent.agent.YuManusAgent;
import com.ry.ryaiagent.agent.academic.AcademicConfig;
import com.ry.ryaiagent.agent.academic.AcademicResearcherAgent;
import com.ry.ryaiagent.agent.code.CodeCraftsmanAgent;
import com.ry.ryaiagent.agent.code.CodeCraftsmanConfig;
import com.ry.ryaiagent.security.SecurityErrorSanitizer;
import com.ry.ryaiagent.service.SessionService;
import com.ry.ryaiagent.tools.TerminateTool;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 多 Agent 协作编排器
 * 串行执行：学术研究员 → 代码工匠
 * 收集上游完整输出后，再传给下游 Agent
 */
@Component
@Slf4j
public class AgentOrchestrator {

    @Resource
    private ChatModel dashscopeChatModel;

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

    private final SessionService sessionService;

    /** MCP 工具提供者（由 spring-ai-starter-mcp-client 自动注入，包含 amap-maps 等工具）
     *  使用 ObjectProvider 实现容错：MCP 服务不可用时返回 null，不影响应用启动 */
    private final ObjectProvider<ToolCallbackProvider> mcpToolCallbackProviderProvider;

    @Value("${app.yu-manus.max-steps:5}")
    private int yuManusMaxSteps;

    @Value("${app.yu-manus.temperature:0.7}")
    private double yuManusTemperature;

    public AgentOrchestrator(
            SessionService sessionService,
            @Qualifier("academicResearcherTools") ObjectProvider<ToolCallback[]> academicResearcherToolsProvider,
            @Qualifier("academicResearcherSystemPrompt") ObjectProvider<String> academicResearcherSystemPromptProvider,
            ObjectProvider<AcademicConfig> academicConfigProvider,
            ObjectProvider<ToolCallbackProvider> mcpToolCallbackProviderProvider) {
        this.sessionService = sessionService;
        this.academicResearcherToolsProvider = academicResearcherToolsProvider;
        this.academicResearcherSystemPromptProvider = academicResearcherSystemPromptProvider;
        this.academicConfigProvider = academicConfigProvider;
        this.mcpToolCallbackProviderProvider = mcpToolCallbackProviderProvider;
    }

    /**
     * 多 Agent 协作入口
     *
     * @param userMessage 用户原始问题
     * @param sessionId   会话 ID
     * @param agentTypes  Agent 类型列表，按顺序串行执行，如 ["academic", "code"]
     * @return SSE 事件流，每条事件携带 agent_source 标识来源
     */
    public Flux<ServerSentEvent<String>> collaborate(String userMessage, String sessionId, List<String> agentTypes) {
        log.info("AgentOrchestrator: collaborate started, agents={}, sessionId={}", agentTypes, sessionId);

        // code+academic 协作模式
        if (agentTypes.size() == 2
                && agentTypes.contains("academic")
                && agentTypes.contains("code")) {
            return collaborateAcademicThenCode(userMessage, sessionId);
        }

        // 通用兜底：YuManusAgent
        if (agentTypes.size() == 1 && agentTypes.contains("general")) {
            return routeToGeneral(userMessage, sessionId);
        }

        // 不支持的组合，降级为通用
        log.warn("Unsupported agent combination: {}, fallback to YuManusAgent", agentTypes);
        return routeToGeneral(userMessage, sessionId);
    }

    /**
     * 路由到通用兜底（YuManusAgent）
     * 创建 per-request 实例，加载历史消息，注入高德地图 MCP 工具，输出带 agent_source 的 SSE 事件
     */
    public Flux<ServerSentEvent<String>> routeToGeneral(String userMessage, String sessionId) {
        log.info("AgentOrchestrator: routing to YuManusAgent for session={}", sessionId);

        // 构建 YuManusAgent 工具集：TerminateTool + 高德地图 MCP 工具
        ToolCallback[] yuManusTools = buildYuManusTools(sessionId);

        // 创建 YuManusAgent 实例（每次请求新建，保证状态隔离）
        YuManusAgent agent = new YuManusAgent(yuManusTools, dashscopeChatModel, yuManusTemperature, yuManusMaxSteps);
        agent.setSessionId(sessionId);

        // 加载历史消息
        loadHistoryMessages(agent, sessionId);

        StringBuilder fullResponse = new StringBuilder();
        AtomicReference<Integer> lastStep = new AtomicReference<>(0);

        return agent.runFlux(userMessage)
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
                            sessionService.saveMessage(sessionId, "yu_manus", "assistant",
                                    fullResponse.toString(), "answer", lastStep.get());
                        } catch (Exception e) {
                            log.warn("Failed to save YuManusAgent response: {}", e.getMessage());
                        }
                    }
                })
                .doOnCancel(() -> {
                    log.info("YuManusAgent cancelled by client");
                    agent.setCancelled(true);
                })
                .map(data -> addAgentSource(data, "yu_manus"));
    }

    /**
     * 构建 YuManusAgent 工具集：TerminateTool + 高德地图 MCP 工具
     * 只有 YuManusAgent 加载高德地图工具，其他 Agent 严格隔离
     */
    private ToolCallback[] buildYuManusTools(String sessionId) {
        List<ToolCallback> tools = new ArrayList<>();

        // 1. 基础工具：TerminateTool
        tools.addAll(List.of(ToolCallbacks.from(new TerminateTool())));

        // 2. 高德地图 MCP 工具（仅 YuManusAgent 加载，严格隔离）
        ToolCallbackProvider mcpToolCallbackProvider = mcpToolCallbackProviderProvider.getIfAvailable();
        if (mcpToolCallbackProvider != null) {
            try {
                ToolCallback[] mcpTools = mcpToolCallbackProvider.getToolCallbacks();
                int amapCount = 0;
                for (ToolCallback tool : mcpTools) {
                    String toolName = tool.getToolDefinition().name();
                    if (isAmapTool(toolName)) {
                        tools.add(tool);
                        amapCount++;
                        log.debug("YuManusAgent loaded amap-maps tool: {}", toolName);
                    }
                }
                log.info("YuManusAgent loaded {} amap-maps MCP tools", amapCount);
            } catch (Exception e) {
                log.warn("Failed to load amap-maps MCP tools, continuing without map tools: {}", e.getMessage());
            }
        }

        return tools.toArray(new ToolCallback[0]);
    }

    /**
     * 判断是否为高德地图相关工具
     * MCP 工具名格式：amap-maps_xxx（Spring AI MCP Client 会以 MCP server 名作为前缀）
     */
    private boolean isAmapTool(String toolName) {
        if (toolName == null) return false;
        String lower = toolName.toLowerCase();
        return lower.startsWith("amap") || lower.contains("amap-maps") || lower.contains("amap_maps");
    }

    /**
     * 学术研究员 → 代码工匠 串行协作
     * ① 学术研究员完整执行，收集全部输出
     * ② 将用户问题 + 学术输出合并，传给代码工匠
     * ③ 对每条 SSE 事件填充 agent_source
     */
    private Flux<ServerSentEvent<String>> collaborateAcademicThenCode(String userMessage, String sessionId) {
        // ─── 阶段1：学术研究员 ───
        AcademicResearcherAgent academicAgent;
        try {
            academicAgent = academicConfigProvider.getObject().createAcademicResearcherAgent(
                    academicResearcherToolsProvider.getObject(), dashscopeChatModel,
                    academicResearcherSystemPromptProvider.getObject()
            );
        } catch (Exception e) {
            log.error("Failed to create Academic Researcher Agent: {}", e.getMessage());
            return Flux.just(ServerSentEvent.<String>builder()
                    .event("message")
                    .data("{\"type\":\"error\",\"content\":\"学术研究员服务暂不可用\",\"step\":0}")
                    .build());
        }

        // 加载历史消息
        loadHistoryMessages(academicAgent, sessionId);

        // 构造强约束 prompt：要求输出 JSON 格式技术方案
        String academicPrompt = buildAcademicPrompt(userMessage);

        // 收集学术研究员完整输出
        StringBuilder academicFullResponse = new StringBuilder();
        AtomicReference<Integer> academicLastStep = new AtomicReference<>(0);

        // 阶段1事件流：学术研究员 → 带 agent_source 标签
        Flux<ServerSentEvent<String>> academicFlux = academicAgent.runFlux(academicPrompt)
                .doOnNext(data -> {
                    try {
                        if (data.contains("\"type\":\"answer\"") || data.contains("\"type\": \"answer\"")) {
                            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                            try {
                                var node = mapper.readTree(data);
                                if (node.has("content")) {
                                    academicFullResponse.append(node.get("content").asText());
                                }
                                if (node.has("step")) {
                                    academicLastStep.set(node.get("step").asInt());
                                }
                            } catch (Exception ignored) {}
                        }
                    } catch (Exception ignored) {}
                })
                // ★ 关键修复：过滤掉学术研究员阶段自己 push 的 done 事件
                // 多 Agent 协作模式下，前端 ChatView 在收到任意 done 事件时会立即关闭 EventSource，
                // 导致后续的 handoff + 代码工匠阶段事件全部丢失。
                // → 解决方案：中间阶段不发 done，让 handoff + 代码工匠的 done 作为真正的结束信号。
                .filter(data -> !(data.contains("\"type\":\"done\"") || data.contains("\"type\": \"done\"")))
                .doOnComplete(() -> {
                    log.info("Academic phase completed, response length: {}", academicFullResponse.length());
                    // 保存学术研究员输出到 session_message
                    if (sessionId != null && !sessionId.isEmpty() && academicFullResponse.length() > 0) {
                        try {
                            sessionService.saveMessage(sessionId, "academic_researcher", "assistant",
                                    academicFullResponse.toString(), "answer", academicLastStep.get());
                        } catch (Exception e) {
                            log.warn("Failed to save academic response: {}", e.getMessage());
                        }
                    }
                })
                .doOnCancel(() -> {
                    log.info("Academic phase cancelled by client");
                    academicAgent.setCancelled(true);
                })
                .map(data -> addAgentSource(data, "academic_researcher"));

        // ─── 阶段2：代码工匠 ───
        // 必须等学术研究员完整输出后，再启动代码工匠
        Flux<ServerSentEvent<String>> codeFlux = Flux.defer(() -> {
            // 检查学术阶段是否被取消
            if (academicAgent.isCancelled()) {
                return Flux.empty();
            }

            String academicOutput = academicFullResponse.toString();
            if (academicOutput.isEmpty()) {
                log.warn("Academic output is empty, skipping code phase");
                return Flux.empty();
            }

            // 合并用户原始问题 + 学术输出，作为代码工匠输入
            String codePrompt = buildCodePrompt(userMessage, academicOutput);
            log.info("Code phase starting, prompt length: {}", codePrompt.length());

            CodeCraftsmanAgent codeAgent = codeCraftsmanConfig.createCodeCraftsmanAgent(
                    codeCraftsmanTools, dashscopeChatModel, codeCraftsmanSystemPrompt
            );

            // 加载历史消息
            loadHistoryMessages(codeAgent, sessionId);

            StringBuilder codeFullResponse = new StringBuilder();
            AtomicReference<Integer> codeLastStep = new AtomicReference<>(0);

            // 阶段2事件流：代码工匠 → 带 agent_source 标签
            return codeAgent.runFlux(codePrompt)
                    .doOnNext(data -> {
                        try {
                            if (data.contains("\"type\":\"answer\"") || data.contains("\"type\": \"answer\"")) {
                                com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                                try {
                                    var node = mapper.readTree(data);
                                    if (node.has("content")) {
                                        codeFullResponse.append(node.get("content").asText());
                                    }
                                    if (node.has("step")) {
                                        codeLastStep.set(node.get("step").asInt());
                                    }
                                } catch (Exception ignored) {}
                            }
                        } catch (Exception ignored) {}
                    })
                    .doOnComplete(() -> {
                        log.info("Code phase completed, response length: {}", codeFullResponse.length());
                        if (sessionId != null && !sessionId.isEmpty() && codeFullResponse.length() > 0) {
                            try {
                                sessionService.saveMessage(sessionId, "code_craftsman", "assistant",
                                        codeFullResponse.toString(), "answer", codeLastStep.get());
                            } catch (Exception e) {
                                log.warn("Failed to save code response: {}", e.getMessage());
                            }
                        }
                    })
                    .doOnCancel(() -> {
                        log.info("Code phase cancelled by client");
                        codeAgent.setCancelled(true);
                    })
                    .map(data -> addAgentSource(data, "code_craftsman"));
        });

        // 串行拼接：学术研究员完整执行 → 代码工匠
        // 在两个阶段之间插入一个 handoff 事件，前端可据此展示"切换到代码工匠"
        Flux<ServerSentEvent<String>> handoffFlux = Flux.just(
                ServerSentEvent.<String>builder()
                        .event("message")
                        .data("{\"type\":\"handoff\",\"agent_source\":\"code_craftsman\",\"content\":\"学术研究完成，开始编码实现\",\"step\":0}")
                        .build()
        );

        return Flux.concat(academicFlux, handoffFlux, codeFlux);
    }

    /**
     * 构造学术研究员协作模式 Prompt：输出自然语言研究报告
     *
     * 设计要点：
     * 1. 学术研究员不需要输出 JSON 协议——下游代码工匠可以直接读自然语言
     * 2. 报告给两个消费者看：①代码工匠用来编码；②终端用户在前端看到
     * 3. 重点是"可执行的技术细节"，而非学术化的格式
     * 4. 强制要求：禁止"预告后再输出"——必须一次性输出完整报告内容，禁止分两步走
     */
    private String buildAcademicPrompt(String userMessage) {
        return """
                用户需求：%s

                你正在参与多 Agent 协作任务：你是「学术研究员」，负责调研并输出一份研究报告。
                下游会有「代码工匠」基于你的报告编写代码。

                【强制输出要求】请在本次回复中一次性、完整地输出以下研究报告（不要先说"我会输出 X"再输出 X，直接输出内容）：

                ## 1. 研究结论摘要
                用 1-2 句话总结核心发现。

                ## 2. 关键算法/技术发现
                列出 2-3 条最核心的技术发现，附论文/资料出处（如 [arXiv:XXXX.XXXXX]）。

                ## 3. 技术实现建议
                具体到可直接编码的程度：算法步骤、调用流程、坑点提示（这是最关键的部分，代码工匠会照着实现）。

                ## 4. 推荐使用的库/框架
                按优先级排序，每个写一句话说明用途。

                ## 5. 数据来源与参考文献
                列出关键论文/官方文档链接。

                ⚠️ 注意：
                - 本次回复必须包含以上 5 个部分的实际内容，禁止只输出"我即将输出报告"的预告
                - 报告受众是工程师，重点是可操作性而非学术格式
                - 用中文撰写，专有名词/库名/论文标题保留英文
                - 不需要再次调用工具，已检索到的论文信息直接组织成报告输出即可
                - 输出完整报告后再调用 doTerminate
                """.formatted(userMessage);
    }

    /**
     * 构造代码工匠 Prompt：用户原始问题 + 学术输出
     *
     * 设计要点：
     * 1. 代码工匠必须先用 writeFile 写代码，再 executeCode 验证
     * 2. 沙箱可能因安全策略或缺少依赖导致 executeCode 失败——这不影响代码交付
     * 3. writeFile 成功 = 代码已生成，用户可以拿走跑。executeCode 只是验证手段，不是目的
     * 4. 强制要求：禁止"预告"——不要先说"我将编写代码"，直接 writeFile 写代码
     */
    private String buildCodePrompt(String userMessage, String academicOutput) {
        return """
                用户需求：%s

                以下是学术研究员给出的研究报告，请基于报告编写完整可运行的代码：

                %s

                【强制工作流程】
                1. 第一步：直接调用 writeFile 写代码文件（不要先解释"我将做什么"，直接写代码）
                2. 第二步：调用 executeCode 验证代码是否可运行
                3. 如果 executeCode 因安全策略（如 Blocked import）或缺少第三方库失败：
                   - 代码仍然有效！writeFile 已经写好了代码文件
                   - 直接在回复中输出完整代码（使用 Markdown 代码块），告知用户在本地环境运行
                   - 然后调用 doTerminate 结束
                4. 如果 executeCode 成功：输出运行结果和代码，然后 doTerminate

                ⚠️ 关键规则：
                - 沙箱执行失败 ≠ 代码生成失败。用户需要的是代码本身，不是沙箱执行结果
                - 沙箱可能因安全策略拦截 import os 等常规操作，这不代表代码有问题
                - 沙箱没有 ultralytics/opencv 等第三方库，但这不影响代码的正确性
                - 禁止因 executeCode 失败就跳过代码输出
                """.formatted(userMessage, academicOutput);
    }

    /**
     * 给 SSE 事件 JSON 添加 agent_source 字段
     * 如果事件已有 agent_source，则不覆盖
     */
    private ServerSentEvent<String> addAgentSource(String data, String agentSource) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            var node = mapper.readTree(data);
            if (!node.has("agent_source")) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) node).put("agent_source", agentSource);
            }
            return ServerSentEvent.<String>builder()
                    .event("message")
                    .data(mapper.writeValueAsString(node))
                    .build();
        } catch (Exception e) {
            // JSON 解析失败，手动拼接
            String injected = data.endsWith("}")
                    ? data.substring(0, data.length() - 1) + ",\"agent_source\":\"" + agentSource + "\"}"
                    : data;
            return ServerSentEvent.<String>builder()
                    .event("message")
                    .data(injected)
                    .build();
        }
    }

    /**
     * 从数据库加载历史消息，注入 Agent 上下文
     */
    private void loadHistoryMessages(BaseAgent agent, String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) return;
        try {
            List<Map<String, Object>> historyRows = sessionService.getSessionMessages(sessionId);
            if (historyRows == null || historyRows.isEmpty()) return;

            int loaded = 0;
            for (Map<String, Object> row : historyRows) {
                String role = (String) row.get("role");
                String content = (String) row.get("content");
                String eventType = (String) row.get("event_type");

                if (!"user".equals(role) && !"assistant".equals(role)) continue;
                if ("assistant".equals(role) && !"answer".equals(eventType)) continue;
                if (content == null || content.isBlank()) continue;

                Message msg = "user".equals(role)
                        ? new UserMessage(content)
                        : new AssistantMessage(content);
                agent.getMessageList().add(msg);
                loaded++;
            }
            log.info("Orchestrator: Loaded {} history messages for session: {}", loaded, sessionId);
        } catch (Exception e) {
            log.warn("Orchestrator: Failed to load history messages for session {}: {}", sessionId, e.getMessage());
        }
    }
}
