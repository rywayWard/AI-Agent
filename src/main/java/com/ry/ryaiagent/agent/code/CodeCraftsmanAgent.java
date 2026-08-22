package com.ry.ryaiagent.agent.code;

import cn.hutool.core.util.StrUtil;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.ry.ryaiagent.advisor.MyLoggerAdvisor;
import com.ry.ryaiagent.agent.ToolCallAgent;
import com.ry.ryaiagent.agent.model.AgentState;
import com.ry.ryaiagent.security.SecurityErrorSanitizer;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.core.io.ClassPathResource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 代码工匠智能体
 * 继承 ToolCallAgent，使用 Flux.create + FluxSink 推送 SSE JSON 事件。
 * 事件类型：thinking / tool_call / tool_result / step / answer / done / error
 *
 * 关键修复：ReAct 循环通过 Schedulers.boundedElastic() 调度到独立线程，
 * 确保 sink.next() 事件能被 subscriber 逐条消费，实现真正的实时流式输出。
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Slf4j
public class CodeCraftsmanAgent extends ToolCallAgent {

    /** 自定义 ChatOptions（支持 temperature 配置，覆盖父类默认值） */
    private final ChatOptions customChatOptions;

    public CodeCraftsmanAgent(ToolCallback[] codeCraftsmanTools, ChatModel chatModel, String systemPrompt, double temperature, int maxSteps) {
        super(codeCraftsmanTools);
        this.setName("codeCraftsman");
        this.setSystemPrompt(systemPrompt);
        this.setNextStepPrompt("""
                Decide the next action and call the tool immediately. Do NOT just describe what you plan to do — actually call the tool.
                1. Need to read code? → call readFile
                2. Need to write/modify code? → call writeFile
                3. Need to verify code? → call executeCode
                4. Need to search solutions? → call searchStackOverflow
                5. Task complete? → output the final code in Markdown code blocks and call doTerminate
                6. If executeCode failed (security policy / missing libraries) but writeFile succeeded → output the complete code and call doTerminate
                
                CRITICAL RULES:
                - ALWAYS call a tool. NEVER just output text about what you will do.
                - Reasoning must be ≤2 sentences. Then immediately call the tool.
                - If you find yourself writing "Let me..." or "I will..." without a tool call, STOP and call the tool instead.
                - Announcing an action without executing it is FORBIDDEN.
                """);
        this.setMaxSteps(maxSteps);
        this.customChatOptions = DashScopeChatOptions.builder()
                .withInternalToolExecutionEnabled(false)
                .withTemperature(temperature)
                .build();
        ChatClient chatClient = ChatClient.builder(chatModel)
                .defaultAdvisors(new MyLoggerAdvisor())
                .build();
        this.setChatClient(chatClient);
    }

    /**
     * 流式执行 Agent，返回 Flux<String>（SSE 事件流）
     * 强制使用 Flux.create + FluxSink，所有 think/act 逻辑在 sink 回调内部执行。
     *
     * 核心修复：使用 Schedulers.boundedElastic().schedule() 将阻塞的 ReAct 循环
     * 调度到独立线程，让 subscriber 线程空闲，逐条消费 sink.next() 事件，
     * 实现真正的实时流式输出（thinking → tool_call → tool_result 逐步推送）。
     */
    @Override
    public Flux<String> runFlux(String userPrompt) {
        return Flux.create(sink -> {
            // 1、基础校验
            if (getState() != AgentState.IDLE) {
                sink.next(jsonEvent(EVENT_ERROR, "Agent is not idle, current state: " + getState(), 0));
                sink.complete();
                return;
            }
            if (StrUtil.isBlank(userPrompt)) {
                sink.next(jsonEvent(EVENT_ERROR, "User prompt cannot be empty", 0));
                sink.complete();
                return;
            }

            // 2、初始化状态
            setState(AgentState.RUNNING);
            getMessageList().add(new UserMessage(userPrompt));

            // ★ 关键修复：将阻塞的 ReAct 循环调度到 boundedElastic 线程池
            // 这样 subscriber 线程不会被阻塞，sink.next() 事件能被逐条消费
            Schedulers.boundedElastic().schedule(() -> {
                try {
                    // 3、ReAct 循环：think → tool_call → act → tool_result
                    for (int i = 0; i < getMaxSteps() && getState() != AgentState.FINISHED && !isCancelled(); i++) {
                        int stepNumber = i + 1;
                        setCurrentStep(stepNumber);
                        log.info("CodeCraftsman executing step {}/{}", stepNumber, getMaxSteps());

                        // ★ 检查 cancelled 标志（前端点击停止按钮后不再执行后续步骤）
                        if (isCancelled()) {
                            log.info("CodeCraftsman cancelled at step {}, stopping ReAct loop", stepNumber);
                            break;
                        }

                        // 推送 step 事件（立刻推送，前端马上能看到步骤进度）
                        emitSinkEvent(sink, EVENT_STEP, "Step " + stepNumber + "/" + getMaxSteps(), stepNumber);

                        // 3.1 Think（推送 thinking + tool_call 事件）
                        boolean shouldAct;
                        try {
                            shouldAct = thinkForStream(sink, stepNumber);
                        } catch (Exception e) {
                            log.error("Think error at step {}: {}", stepNumber, e.getMessage());
                            emitSinkEvent(sink, EVENT_ERROR, "Think error: " + SecurityErrorSanitizer.sanitize(e.getMessage(), "思考阶段异常"), stepNumber);
                            break;
                        }

                        // ★ Think 后再次检查 cancelled
                        if (isCancelled()) {
                            log.info("CodeCraftsman cancelled after think at step {}", stepNumber);
                            break;
                        }

                        if (!shouldAct) {
                            // 不需要调用工具，思考完成
                            break;
                        }

                        // 3.2 Act（推送 tool_result 事件）
                        try {
                            actForStream(sink, stepNumber);
                            if (getState() == AgentState.FINISHED) {
                                break;
                            }
                        } catch (Exception e) {
                            log.error("Act error at step {}: {}", stepNumber, e.getMessage());
                            emitSinkEvent(sink, EVENT_ERROR, "Act error: " + SecurityErrorSanitizer.sanitize(e.getMessage(), "执行阶段异常"), stepNumber);
                            break;
                        }
                    }

                    // ★ 如果是 cancelled 终止，推送 done 事件（保留已有 answer 片段）
                    if (isCancelled()) {
                        emitSinkEvent(sink, EVENT_DONE, "Cancelled by user", getCurrentStep());
                    } else {
                        // 4、检查是否超出步骤限制
                        if (getCurrentStep() >= getMaxSteps() && getState() != AgentState.FINISHED) {
                            setState(AgentState.FINISHED);
                            emitSinkEvent(sink, EVENT_STEP, "Reached max steps (" + getMaxSteps() + ")", getCurrentStep());
                        }

                        // 5、获取最终答案（只推送一次完整 answer）
                        String finalAnswer = getFinalAnswer();
                        if (StrUtil.isNotBlank(finalAnswer)) {
                            emitSinkEvent(sink, EVENT_ANSWER, finalAnswer, getCurrentStep());
                        }

                        // 6、推送 done 事件
                        emitSinkEvent(sink, EVENT_DONE, "Task completed", getCurrentStep());
                    }

                } catch (Exception e) {
                    setState(AgentState.ERROR);
                    log.error("CodeCraftsman execution error", e);
                    emitSinkEvent(sink, EVENT_ERROR, "Execution error: " + SecurityErrorSanitizer.sanitize(e.getMessage(), "执行异常"), getCurrentStep());
                } finally {
                    this.cleanup();
                    sink.complete();
                }
            });
        });
    }

    /**
     * 获取最终答案（从最后一条助手消息中提取）
     */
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

    /**
     * 从 classpath 加载 Prompt 文本
     */
    public static String loadPrompt(String resourcePath) {
        try {
            ClassPathResource resource = new ClassPathResource(resourcePath);
            return resource.getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Failed to load prompt from: " + resourcePath, e);
        }
    }
}
