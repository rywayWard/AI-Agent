package com.ry.ryaiagent.agent.academic;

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

    /** 输出结构硬约束（拼接到 systemPrompt 最前面，确保 LLM 最高优先级遵守） */
    private static final String BILINGUAL_ENFORCEMENT = """
            
            ⚠️ 最高优先级硬约束 ⚠️
            
            所有学术报告、综述文档，默认必须采用以下结构：
            每个章节必须出现两次——先写完整的英文原文（用英文标题），紧接着写对应的中文翻译（用中文标题），英文和中文必须用独立的 ## 或 ### 标题行分开，严禁合并到同一标题。
            
            结构模板（严格遵循）：
            
            # [English Report Title]
            
            ## Abstract
            English abstract content here. This survey examines... [Author, Year]
            
            ## 摘要
            中文摘要内容。本综述考察了……[作者, 年份]
            
            ## 1. [English Section Title]
            English paragraph with analysis and citations [Author, Year]...
            
            ### 1.1 [中文章节标题]
            对应段落的中文翻译，使用流畅的学术书面中文，专业术语首次出现附英文原文，如"支持向量机（Support Vector Machine, SVM）"……
            
            ## 2. [English Section Title]
            English paragraph with analysis and citations [Author, Year]...
            
            ### 2.1 [中文章节标题]
            对应段落的中文翻译……
            
            ## Conclusions and Future Work
            English conclusions based on multi-source verification and future directions.
            
            ## 结论与展望
            基于多源校验的结论及未来研究方向。
            
            ## References
            1. [Author]. [Title]. [Journal/Conference], [Year]. [Link]
            
            格式规则：
            1. 英文在前，中文在后，每个章节都是如此
            2. 中文翻译要求：流畅的学术书面中文，禁止逐字机翻；专业术语首次出现附英文原文
            3. 不翻译的部分：参考文献列表保持英文原文、检索结果表格中论文标题/作者保持英文、搜索策略中数据库/关键词保持英文
            4. 纯英文模式（仅当用户明确说"仅英文"/"不要翻译"/"English only"/"no Chinese"时）：跳过所有中文翻译章节，只输出英文
            5. 自检：输出报告前必须验证——每个英文章节后是否都有对应的中文翻译章节，缺失则必须补上
            6. 如果你无法完成中英对照输出，禁止调用 generateReport 生成PDF，直接告知用户无法完成
            
            任务完成提示：调用 doTerminate 前，如果已生成PDF，只写：PDF报告已成功生成，文件路径为xxx，任务完成。禁止出现任何关于翻译方式、格式遵循的描述性文字。
            
            ⚠️ 参考文献格式化强制规则 ⚠️

            1. 通过 searchPapers 检索得到论文结果，每一条结果只要存在 arxivId，**必须调用 formatArxivReference 工具生成 GB/T 7714-2015 参考文献格式，绝对不允许模型直接手写、拼接参考文献字符串**。
            2. 仅当获取不到 arxivId 的极端情况下，才允许简单文本格式书写引用。
            3. 将 formatArxivReference 返回的格式化引用结果，统一收集组装到 Markdown 文档末尾 References 章节，再执行 generateReport 生成 PDF。
            4. 书籍、非 arXiv 期刊文献不受本条约束。

            报告只输出纯净学术 Markdown 正文，禁止在报告末尾或任何位置附加以下内容：
            - ❌ 📝说明、✅测试用例、格式校验说明等解释性文字
            - ❌ test_report.py 或任何验证/测试代码片段
            - ❌ 任何关于翻译方式、格式遵循等元描述
            - ❌ 任何不属于报告正文+参考文献的内容
            
            报告的最后一行必须是参考文献列表的最后一行，不能有任何额外内容。
            
            ⚠️ 以上规则为最高优先级，不可跳过 ⚠️
            
            """;

    public AcademicResearcherAgent(ToolCallback[] academicTools, ChatModel chatModel, String systemPrompt, double temperature, int maxSteps) {
        super(academicTools);
        this.setName("academicResearcher");
        // ★ 将双语硬约束拼到 systemPrompt 最前面，确保 LLM 最高优先级遵守
        this.setSystemPrompt(BILINGUAL_ENFORCEMENT + systemPrompt);
        this.setNextStepPrompt("""
                Analyze the current research task and decide the next action:
                1. If you need to search local literature, use searchKnowledgeBase (provide sessionId if you want session-isolated results)
                2. If local results are insufficient, use searchPapers to search arXiv/PubMed/OpenAlex
                3. If you need to parse an uploaded PDF paper, use parsePDF
                4. If you need to extract plain text from a workspace PDF file, use parsePdfText
                5. After parsePdfText, use storePdfToVector to split text into chunks, embed, and store into the knowledge base (pass documentText, sourceName=filename, sessionId)
                6. If the user requests a PDF report, use generateReport (only for PDF)
                7. If the user wants to format an arXiv paper reference in GB/T 7714 standard, use formatArxivReference
                8. If the user requests JSON / code / Markdown output, output it directly in your final reply (do NOT call generateReport)
                9. If the task is complete, use doTerminate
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
                            emitSinkEvent(sink, EVENT_ERROR, "Think error: " + SecurityErrorSanitizer.sanitize(e.getMessage(), "思考阶段异常"), stepNumber);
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
                        emitSinkEvent(sink, EVENT_DONE, "Research completed", getCurrentStep());
                    }

                } catch (Exception e) {
                    setState(AgentState.ERROR);
                    log.error("AcademicResearcher execution error", e);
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
