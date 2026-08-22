package com.ry.ryaiagent.agent;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.ry.ryaiagent.agent.model.AgentState;
import com.ry.ryaiagent.security.SecurityErrorSanitizer;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;
import reactor.core.publisher.FluxSink;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 处理工具调用的基础代理类。
 * thinkForStream() 和 actForStream() 接收 FluxSink 参数，在关键节点推送 SSE 事件。
 * 完整 ReAct 循环：think → 推送 tool_call → act → 推送 tool_result
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Slf4j
public abstract class ToolCallAgent extends ReActAgent {

    // 可用的工具
    private final ToolCallback[] availableTools;

    // 保存工具调用信息的响应结果（要调用哪些工具）
    protected ChatResponse toolCallChatResponse;

    // 工具调用管理者
    private final ToolCallingManager toolCallingManager;

    // 禁用 Spring AI 内置的工具调用机制，自己维护选项和消息上下文
    private final ChatOptions chatOptions;

    public ToolCallAgent(ToolCallback[] availableTools) {
        super();
        this.availableTools = availableTools;
        this.toolCallingManager = ToolCallingManager.builder().build();
        this.chatOptions = DashScopeChatOptions.builder()
                .withInternalToolExecutionEnabled(false)
                .build();
    }

    /**
     * 思考阶段（流式版本），推送 thinking 和 tool_call 事件
     * 每一次 LLM 调用完成后立刻通过 sink 推送事件，做到实时流式输出
     *
     * @param sink       FluxSink，用于推送 SSE 事件
     * @param stepNumber 当前步骤
     * @return true=需要调用工具，false=不需要
     */
    public boolean thinkForStream(FluxSink<String> sink, int stepNumber) {
        // 1、拼接下一步提示词
        if (StrUtil.isNotBlank(getNextStepPrompt())) {
            UserMessage userMessage = new UserMessage(getNextStepPrompt());
            getMessageList().add(userMessage);
        }

        // 2、推送 thinking 事件：正在分析问题（立刻推送，前端马上能看到）
        emitSinkEvent(sink, EVENT_THINKING, "正在分析问题...", stepNumber);

        // 3、调用 LLM（阻塞调用，完成后立刻推送后续事件）
        List<Message> messageList = getMessageList();
        Prompt prompt = new Prompt(messageList, this.chatOptions);
        try {
            ChatResponse chatResponse = getChatClient().prompt(prompt)
                    .system(getSystemPrompt())
                    .toolCallbacks(availableTools)
                    .call()
                    .chatResponse();

            // 记录响应，供 Act 阶段使用
            this.toolCallChatResponse = chatResponse;

            // 4、解析工具调用结果
            AssistantMessage assistantMessage = chatResponse.getResult().getOutput();
            List<AssistantMessage.ToolCall> toolCallList = assistantMessage.getToolCalls();
            String thoughtText = assistantMessage.getText();

            log.info("{} thinking: {}", getName(), thoughtText);
            log.info("{} selected {} tools", getName(), toolCallList.size());

            // 5、推送 tool_call 事件（每个工具调用立刻推送）
            // SSE 展示层脱敏：filePath 磁盘路径替换为纯文件名，防止服务器目录泄露
            if (!toolCallList.isEmpty()) {
                for (AssistantMessage.ToolCall toolCall : toolCallList) {
                    String sanitizedArgs = ToolResultFormatter.sanitizeToolCallArgs(toolCall.arguments());
                    String toolCallInfo = String.format("Tool: %s, Args: %s", toolCall.name(), sanitizedArgs);
                    emitSinkEvent(sink, EVENT_TOOL_CALL, toolCallInfo, stepNumber, toolCall.name());
                    log.info(toolCallInfo);
                }
                return true;
            } else {
                // 不调用工具，记录助手消息
                getMessageList().add(assistantMessage);
                return false;
            }
        } catch (Exception e) {
            log.error("{} think error: {}", getName(), e.getMessage());
            // 恢复策略：从已有消息中提取有效内容，而不是只输出错误
            String recoveryContent = extractRecoveryContent();
            if (StrUtil.isNotBlank(recoveryContent)) {
                log.info("{} recovered content from previous steps ({} chars)", getName(), recoveryContent.length());
                getMessageList().add(new AssistantMessage(recoveryContent));
            } else {
                getMessageList().add(new AssistantMessage("处理时遇到了错误：" + SecurityErrorSanitizer.sanitize(e.getMessage(), "服务内部异常")));
            }
            return false;
        }
    }

    /**
     * 行动阶段（流式版本），推送 tool_result 事件
     * 每个工具执行完毕后立刻通过 sink 推送结果，做到实时流式输出
     *
     * @param sink       FluxSink，用于推送 SSE 事件
     * @param stepNumber 当前步骤
     * @return 执行结果
     */
    public String actForStream(FluxSink<String> sink, int stepNumber) {
        if (toolCallChatResponse == null || !toolCallChatResponse.hasToolCalls()) {
            return "没有工具需要调用";
        }

        // 执行工具
        Prompt prompt = new Prompt(getMessageList(), this.chatOptions);
        ToolExecutionResult toolExecutionResult = toolCallingManager.executeToolCalls(prompt, toolCallChatResponse);
        setMessageList(toolExecutionResult.conversationHistory());

        ToolResponseMessage toolResponseMessage = (ToolResponseMessage) CollUtil.getLast(toolExecutionResult.conversationHistory());

        // 判断是否调用了终止工具
        boolean terminateToolCalled = toolResponseMessage.getResponses().stream()
                .anyMatch(response -> response.name().equals("doTerminate"));
        if (terminateToolCalled) {
            setState(AgentState.FINISHED);
        }

        // 推送 tool_result 事件（每个工具结果立刻推送，前端逐步看到）
        // content = 用户可读摘要，detail = 原始完整JSON数据（折叠展开查看）
        String results = toolResponseMessage.getResponses().stream()
                .map(response -> {
                    String rawResult = String.valueOf(response.responseData());
                    String summary = ToolResultFormatter.formatSummary(response.name(), rawResult);
                    emitSinkEvent(sink, EVENT_TOOL_RESULT, summary, stepNumber, response.name(), rawResult);
                    log.info("Tool {} result: {}", response.name(), rawResult);
                    return rawResult;
                })
                .collect(Collectors.joining("\n"));

        return results;
    }

    /**
     * 从已有消息历史中提取恢复内容
     * 当 LLM 调用失败（如 400 错误）时，如果之前的步骤已产出有效内容，
     * 优先输出这些内容而非只展示错误信息
     */
    protected String extractRecoveryContent() {
        List<Message> messages = getMessageList();
        StringBuilder sb = new StringBuilder();
        for (Message msg : messages) {
            if (msg instanceof AssistantMessage assistantMsg) {
                String text = assistantMsg.getText();
                if (StrUtil.isNotBlank(text) && text.length() > 20) {
                    sb.append(text).append("\n\n");
                }
            }
        }
        return sb.toString().trim();
    }

    // ────────────────────── 同步版本（保留兼容） ──────────────────────

    @Override
    public boolean think() {
        if (StrUtil.isNotBlank(getNextStepPrompt())) {
            UserMessage userMessage = new UserMessage(getNextStepPrompt());
            getMessageList().add(userMessage);
        }
        List<Message> messageList = getMessageList();
        Prompt prompt = new Prompt(messageList, this.chatOptions);
        try {
            ChatResponse chatResponse = getChatClient().prompt(prompt)
                    .system(getSystemPrompt())
                    .toolCallbacks(availableTools)
                    .call()
                    .chatResponse();
            this.toolCallChatResponse = chatResponse;
            AssistantMessage assistantMessage = chatResponse.getResult().getOutput();
            List<AssistantMessage.ToolCall> toolCallList = assistantMessage.getToolCalls();
            String result = assistantMessage.getText();
            log.info(getName() + "的思考：" + result);
            log.info(getName() + "选择了 " + toolCallList.size() + " 个工具来使用");
            String toolCallInfo = toolCallList.stream()
                    .map(toolCall -> String.format("工具名称：%s，参数：%s", toolCall.name(), toolCall.arguments()))
                    .collect(Collectors.joining("\n"));
            log.info(toolCallInfo);
            if (toolCallList.isEmpty()) {
                getMessageList().add(assistantMessage);
                return false;
            } else {
                return true;
            }
        } catch (Exception e) {
            log.error(getName() + "的思考过程遇到了问题：" + e.getMessage());
            getMessageList().add(new AssistantMessage("处理时遇到了错误：" + SecurityErrorSanitizer.sanitize(e.getMessage(), "服务内部异常")));
            return false;
        }
    }

    @Override
    public String act() {
        if (!toolCallChatResponse.hasToolCalls()) {
            return "没有工具需要调用";
        }
        Prompt prompt = new Prompt(getMessageList(), this.chatOptions);
        ToolExecutionResult toolExecutionResult = toolCallingManager.executeToolCalls(prompt, toolCallChatResponse);
        setMessageList(toolExecutionResult.conversationHistory());
        ToolResponseMessage toolResponseMessage = (ToolResponseMessage) CollUtil.getLast(toolExecutionResult.conversationHistory());
        boolean terminateToolCalled = toolResponseMessage.getResponses().stream()
                .anyMatch(response -> response.name().equals("doTerminate"));
        if (terminateToolCalled) {
            setState(AgentState.FINISHED);
        }
        String results = toolResponseMessage.getResponses().stream()
                .map(response -> "工具 " + response.name() + " 返回的结果：" + response.responseData())
                .collect(Collectors.joining("\n"));
        log.info(results);
        return results;
    }
}
