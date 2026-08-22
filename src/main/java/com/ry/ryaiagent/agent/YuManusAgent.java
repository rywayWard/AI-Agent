package com.ry.ryaiagent.agent;

import cn.hutool.core.util.StrUtil;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.ry.ryaiagent.advisor.MyLoggerAdvisor;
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
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;
import reactor.core.scheduler.Schedulers;

import java.util.List;

/**
 * 通用兜底智能体（YuManus Agent）
 * 继承 ToolCallAgent，输出统一 SSE 流式事件，携带 agent_source:"yu_manus"
 *
 * 定位：非代码、非学术、非恋爱的通用问答场景
 * 工具集：TerminateTool + 高德地图 MCP 工具（仅此 Agent 加载，严格隔离）
 *
 * 部署备注：
 * > Linux服务器部署：MCP配置中command从npx.cmd修改为npx；通过环境变量注入AMAP_MAPS_API_KEY。
 * > 注意：amap-maps MCP仅具备地理天气类工具（天气查询、地址转换、POI地点、路线规划），
 * > 不提供通用网页搜索能力。
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Slf4j
public class YuManusAgent extends ToolCallAgent {

    /** 自定义 ChatOptions */
    private final ChatOptions customChatOptions;

    /** 当前会话 ID（用于消息落库等场景） */
    private String sessionId;

    private static final String YU_MANUS_SYSTEM_PROMPT = """
            你是星云 AI 通用助手，负责处理各类日常问题、知识问答、文本创作等通用任务。

            回答要求：
            1. 用中文回答，语言简洁明了，条理清晰
            2. 对于专业领域问题（编程、学术、情感），建议用户使用对应的专家智能体
            3. 对于创作类问题（文案、故事、邮件等），发挥创意给出高质量回答

            高德地图工具使用：
            你拥有高德地图工具，可以查询国内城市天气、地址、地点、路线规划。
            没有通用网页搜索能力，无法搜索新闻、技术文档、论文；非地图天气类问题直接依靠自身知识回答，不要编造网络信息。
            """;

    private static final String YU_MANUS_NEXT_STEP_PROMPT = """
            Based on the user's question, provide a clear and helpful response.
            If the task is complete, use the doTerminate tool to end the interaction.
            Do not attempt to use tools you don't have access to.
            """;

    public YuManusAgent(ToolCallback[] tools, ChatModel chatModel, double temperature, int maxSteps) {
        super(tools);
        this.setName("yuManus");
        this.setSystemPrompt(YU_MANUS_SYSTEM_PROMPT);
        this.setNextStepPrompt(YU_MANUS_NEXT_STEP_PROMPT);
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
     * 使用 Flux.create + FluxSink + Schedulers.boundedElastic() 模式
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

            // 3、调度到独立线程执行 ReAct 循环
            Schedulers.boundedElastic().schedule(() -> {
                try {
                    for (int i = 0; i < getMaxSteps() && getState() != AgentState.FINISHED && !isCancelled(); i++) {
                        int stepNumber = i + 1;
                        setCurrentStep(stepNumber);

                        if (isCancelled()) {
                            log.info("YuManusAgent cancelled at step {}", stepNumber);
                            break;
                        }

                        emitSinkEvent(sink, EVENT_STEP, "Step " + stepNumber + "/" + getMaxSteps(), stepNumber);

                        boolean shouldAct;
                        try {
                            shouldAct = thinkForStream(sink, stepNumber);
                        } catch (Exception e) {
                            log.error("YuManusAgent think error at step {}: {}", stepNumber, e.getMessage());
                            emitSinkEvent(sink, EVENT_ERROR, "Think error: " + SecurityErrorSanitizer.sanitize(e.getMessage(), "思考阶段异常"), stepNumber);
                            break;
                        }

                        if (isCancelled()) break;
                        if (!shouldAct) break;

                        try {
                            actForStream(sink, stepNumber);
                            if (getState() == AgentState.FINISHED) break;
                        } catch (Exception e) {
                            log.error("YuManusAgent act error at step {}: {}", stepNumber, e.getMessage());
                            emitSinkEvent(sink, EVENT_ERROR, "Act error: " + SecurityErrorSanitizer.sanitize(e.getMessage(), "执行阶段异常"), stepNumber);
                            break;
                        }
                    }

                    if (isCancelled()) {
                        emitSinkEvent(sink, EVENT_DONE, "Cancelled by user", getCurrentStep());
                    } else {
                        if (getCurrentStep() >= getMaxSteps() && getState() != AgentState.FINISHED) {
                            setState(AgentState.FINISHED);
                        }

                        String finalAnswer = getFinalAnswer();
                        if (StrUtil.isNotBlank(finalAnswer)) {
                            emitSinkEvent(sink, EVENT_ANSWER, finalAnswer, getCurrentStep());
                        }

                        emitSinkEvent(sink, EVENT_DONE, "Task completed", getCurrentStep());
                    }

                } catch (Exception e) {
                    setState(AgentState.ERROR);
                    log.error("YuManusAgent execution error", e);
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
}
