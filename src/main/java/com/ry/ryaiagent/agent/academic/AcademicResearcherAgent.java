package com.ry.ryaiagent.agent.academic;

import cn.hutool.core.util.StrUtil;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.ry.ryaiagent.advisor.MyLoggerAdvisor;
import com.ry.ryaiagent.agent.ToolCallAgent;
import com.ry.ryaiagent.agent.model.AgentState;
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
 * 学术研究员智能体
 * 继承 ToolCallAgent，使用 Flux.create + FluxSink 推送 SSE JSON 事件。
 * 思考事件文案：正在检索本地知识库、正在调用PaperSearch MCP搜索论文
 *
 * 关键修复：ReAct 循环通过 Schedulers.boundedElastic() 调度到独立线程，
 * 确保 sink.next() 事件能被 subscriber 逐条消费，实现真正的实时流式输出。
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Slf4j
public class AcademicResearcherAgent extends ToolCallAgent {

    /** 自定义 ChatOptions（temperature=0.5，学术研究需要适度创造性） */
    private final ChatOptions customChatOptions;

    public AcademicResearcherAgent(ToolCallback[] academicTools, ChatModel chatModel, String systemPrompt, double temperature, int maxSteps) {
        super(academicTools);
        this.setName("academicResearcher");
        this.setSystemPrompt(systemPrompt);
        this.setNextStepPrompt("""
                Analyze the current research task and decide the next action:
                1. If you need to search local literature, use searchKnowledgeBase
                2. If local results are insufficient, use searchPapers to search arXiv/PubMed/OpenAlex
                3. If you need to parse an uploaded PDF paper, use parsePDF
                4. If the user requests a PDF report, use generateReport (only for PDF)
                5. If the user requests JSON / code / Markdown output, output it directly in your final reply (do NOT call generateReport)
                6. If the task is complete, use doTerminate
                Note: searchPapers results are automatically cached to local knowledge base.
                Always explain your reasoning before taking action. Ensure all claims are backed by citations.
                IMPORTANT: Before calling doTerminate, if you mentioned you would output X, Y, Z, you MUST include the full X, Y, Z content in your final reply. Never "announce without executing".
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
                    // 3、ReAct 循环
                    for (int i = 0; i < getMaxSteps() && getState() != AgentState.FINISHED && !isCancelled(); i++) {
                        int stepNumber = i + 1;
                        setCurrentStep(stepNumber);
                        log.info("AcademicResearcher executing step {}/{}", stepNumber, getMaxSteps());

                        // ★ 检查 cancelled 标志（前端点击停止按钮后不再执行后续步骤）
                        if (isCancelled()) {
                            log.info("AcademicResearcher cancelled at step {}, stopping ReAct loop", stepNumber);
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
                            emitSinkEvent(sink, EVENT_ERROR, "Think error: " + e.getMessage(), stepNumber);
                            break;
                        }

                        // ★ Think 后再次检查 cancelled
                        if (isCancelled()) {
                            log.info("AcademicResearcher cancelled after think at step {}", stepNumber);
                            break;
                        }

                        if (!shouldAct) {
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
                            emitSinkEvent(sink, EVENT_ERROR, "Act error: " + e.getMessage(), stepNumber);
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
                        emitSinkEvent(sink, EVENT_DONE, "Research completed", getCurrentStep());
                    }

                } catch (Exception e) {
                    setState(AgentState.ERROR);
                    log.error("AcademicResearcher execution error", e);
                    emitSinkEvent(sink, EVENT_ERROR, "Execution error: " + e.getMessage(), getCurrentStep());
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
