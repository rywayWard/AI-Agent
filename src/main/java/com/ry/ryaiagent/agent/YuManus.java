package com.ry.ryaiagent.agent;


import com.ry.ryaiagent.advisor.MyLoggerAdvisor;
import com.ry.ryaiagent.agent.model.AgentState;
import com.ry.ryaiagent.security.SecurityErrorSanitizer;
import cn.hutool.core.util.StrUtil;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.List;

/**
 * 鱼皮的 AI 超级智能体（已废弃，保留作参考）
 * 已被 YuManusAgent 替代：per-request 创建，状态隔离，统一 SSE 事件格式
 *
 * @deprecated 使用 {@link com.ry.ryaiagent.agent.YuManusAgent} 替代
 */
@Deprecated
@EqualsAndHashCode(callSuper = true)
@Data
@Slf4j
public class YuManus extends ToolCallAgent {

    public YuManus(ToolCallback[] allTools, ChatModel dashscopeChatModel,
                   @Value("${app.yu-manus.max-steps:5}") int maxSteps) {
        super(allTools);
        this.setName("yuManus");
        String SYSTEM_PROMPT = """
                You are a general-purpose AI assistant. You help users with everyday questions, general knowledge, and simple tasks.
                You have various tools at your disposal for basic operations.
                For specialized tasks (coding, academic research, relationship advice), users should consult the dedicated specialist agents.
                """;
        this.setSystemPrompt(SYSTEM_PROMPT);
        String NEXT_STEP_PROMPT = """
                Based on user needs, proactively select the most appropriate tool or combination of tools.
                For complex tasks, you can break down the problem and use different tools step by step to solve it.
                After using each tool, clearly explain the execution results and suggest the next steps.
                If you want to stop the interaction at any point, use the `terminate` tool/function call.
                """;
        this.setNextStepPrompt(NEXT_STEP_PROMPT);
        this.setMaxSteps(maxSteps);
        // 初始化 AI 对话客户端
        ChatClient chatClient = ChatClient.builder(dashscopeChatModel)
                .defaultAdvisors(new MyLoggerAdvisor())
                .build();
        this.setChatClient(chatClient);
    }

    /**
     * 流式执行（YuManus 使用 Flux.create + FluxSink 模式）
     */
    @Override
    public Flux<String> runFlux(String userPrompt) {
        return Flux.create(sink -> {
            if (getState() != AgentState.IDLE) {
                sink.next(jsonEvent(EVENT_ERROR, "Agent is not idle", 0));
                sink.complete();
                return;
            }
            if (StrUtil.isBlank(userPrompt)) {
                sink.next(jsonEvent(EVENT_ERROR, "User prompt cannot be empty", 0));
                sink.complete();
                return;
            }

            setState(AgentState.RUNNING);
            getMessageList().add(new UserMessage(userPrompt));

            try {
                for (int i = 0; i < getMaxSteps() && getState() != AgentState.FINISHED; i++) {
                    int stepNumber = i + 1;
                    setCurrentStep(stepNumber);
                    emitSinkEvent(sink, EVENT_STEP, "Step " + stepNumber + "/" + getMaxSteps(), stepNumber);

                    boolean shouldAct = thinkForStream(sink, stepNumber);
                    if (!shouldAct) break;

                    actForStream(sink, stepNumber);
                    if (getState() == AgentState.FINISHED) break;
                }

                if (getCurrentStep() >= getMaxSteps() && getState() != AgentState.FINISHED) {
                    setState(AgentState.FINISHED);
                }

                String finalAnswer = getFinalAnswer();
                if (StrUtil.isNotBlank(finalAnswer)) {
                    emitSinkEvent(sink, EVENT_ANSWER, finalAnswer, getCurrentStep());
                }

                emitSinkEvent(sink, EVENT_DONE, "Task completed", getCurrentStep());
            } catch (Exception e) {
                setState(AgentState.ERROR);
                emitSinkEvent(sink, EVENT_ERROR, "Execution error: " + SecurityErrorSanitizer.sanitize(e.getMessage(), "执行异常"), getCurrentStep());
            } finally {
                this.cleanup();
                sink.complete();
            }
        });
    }

    private String getFinalAnswer() {
        List<Message> messages = getMessageList();
        for (int i = messages.size() - 1; i >= 0; i--) {
            Message msg = messages.get(i);
            if (msg instanceof AssistantMessage assistantMsg) {
                String text = assistantMsg.getText();
                if (StrUtil.isNotBlank(text)) {
                    return text;
                }
            }
        }
        return "";
    }
}
