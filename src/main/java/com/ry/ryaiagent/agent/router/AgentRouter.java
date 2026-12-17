package com.ry.ryaiagent.agent.router;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.Set;

/**
 * 意图识别路由组件
 * 根据用户输入，调用 LLM 判断应该路由到哪个专家 Agent
 * 只输出固定标签：code / academic / love / general
 */
@Component
@Slf4j
public class AgentRouter {

    private static final Set<String> ALLOWED_TAGS = Set.of("code", "academic", "love", "code+academic", "general");
    private static final int MAX_INPUT_CODE_POINTS = 1000;
    private final ChatClient chatClient;
    private final String primaryModel;
    private final String fallbackModel;
    private final double temperature;
    private final boolean enabled;
    private final CircuitBreaker primaryBreaker = breaker("router-primary");
    private final CircuitBreaker fallbackBreaker = breaker("router-fallback");

    private static final String ROUTER_PROMPT = """
            你是一个意图分类器，根据用户的问题判断应该路由到哪个专家。

            分类规则：

            【academic 学术研究员】（以下关键词一律路由到 academic，禁止路由到 code）：
            - PDF 报告/文件生成、生成 PDF、导出 PDF、pdf格式
            - 学术报告、综述报告、研究报告、文献综述、学术综述
            - 论文检索、论文搜索、论文阅读、arXiv、PubMed、OpenAlex
            - 文献查询、知识库查询、检索论文
            - 任何涉及"报告""综述""文献""论文"的需求
            ⚠️ 重要：生成 PDF 学术报告属于学术研究员职责，代码工匠不处理学术报告和 PDF 文档生成。

            【code 代码工匠】（仅处理以下编码类任务）：
            - 编程、写代码、调试代码、运行代码、执行脚本
            - 数据分析、数据可视化、绘图（用代码实现）
            - 算法实现、软件开发、文件操作
            ⚠️ 注意：如果用户说"生成 PDF 报告"，这是学术任务，不是编码任务，路由到 academic。

            【love 恋爱大师】：
            - 恋爱、情感、人际关系、约会、表白、分手、婚姻等情感问题

            【code+academic】：
            - 同时涉及学术研究和代码编写的复合需求，如"搜索论文并实现算法代码"、"帮我写一个论文检索脚本并测试"
            ⚠️ 仅当用户明确要求"写代码"+"学术研究"两者结合时才使用此标签，单纯生成报告不算 code+academic

            【general 通用助手】：
            - 不属于以上任何分类的普通通用问题

            只输出一个标签，不要输出任何其他内容。
            可选标签：code、academic、love、code+academic、general
            """;

    public AgentRouter(ChatModel dashscopeChatModel,
                       @Value("${app.router.model:qwen-plus}") String primaryModel,
                       @Value("${app.router.fallback-model:}") String fallbackModel,
                       @Value("${app.router.temperature:0.0}") double temperature,
                       @Value("${app.router.enabled:true}") boolean enabled) {
        this.chatClient = ChatClient.builder(dashscopeChatModel).build();
        this.primaryModel = primaryModel.trim();
        this.fallbackModel = fallbackModel.trim();
        this.temperature = temperature;
        this.enabled = enabled;
    }

    /** Classify once per available model. Agent/tool execution is outside this fallback. */
    public String route(String userInput) {
        if (!enabled || userInput == null || userInput.isBlank()) return "general";
        int length = userInput.codePointCount(0, userInput.length());
        String input = length > MAX_INPUT_CODE_POINTS
                ? userInput.substring(0, userInput.offsetByCodePoints(0, MAX_INPUT_CODE_POINTS))
                : userInput;
        String primary = classify(input, primaryModel, primaryBreaker);
        if (primary != null) return primary;
        if (!fallbackModel.isEmpty() && !fallbackModel.equals(primaryModel)) {
            String fallback = classify(input, fallbackModel, fallbackBreaker);
            if (fallback != null) return fallback;
        }
        return "general";
    }

    private String classify(String input, String model, CircuitBreaker circuitBreaker) {
        try {
            return circuitBreaker.executeSupplier(() -> {
                String response = chatClient.prompt()
                        .system(ROUTER_PROMPT)
                        .user(input)
                        .options(DashScopeChatOptions.builder().withModel(model).withTemperature(temperature).build())
                        .call()
                        .content();
                String tag = response == null ? "" : response.strip().toLowerCase(Locale.ROOT);
                if ("academic+code".equals(tag)) return "code+academic";
                if (!ALLOWED_TAGS.contains(tag)) throw new IllegalStateException("Router output is not an allowed tag");
                return tag;
            });
        } catch (RuntimeException error) {
            log.warn("Classification attempt failed: path={}, reason={}", circuitBreaker.getName(),
                    error.getClass().getSimpleName());
            return null;
        }
    }

    private static CircuitBreaker breaker(String name) {
        return CircuitBreaker.of(name, CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(60)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(2)
                .build());
    }
}
