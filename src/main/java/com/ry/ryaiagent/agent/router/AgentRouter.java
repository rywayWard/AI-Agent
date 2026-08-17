package com.ry.ryaiagent.agent.router;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 意图识别路由组件
 * 根据用户输入，调用 LLM 判断应该路由到哪个专家 Agent
 * 只输出固定标签：code / academic / love / general
 */
@Component
@Slf4j
public class AgentRouter {

    private final ChatModel chatModel;

    @Value("${app.router.model:qwen-plus}")
    private String routerModel;

    @Value("${app.router.temperature:0.0}")
    private double routerTemperature;

    @Value("${app.router.enabled:true}")
    private boolean enabled;

    private static final String ROUTER_PROMPT = """
            你是一个意图分类器，根据用户的问题判断应该路由到哪个专家。
            
            分类规则：
            - code：用户问题涉及编程、代码编写、调试、算法、软件开发、文件操作、代码执行等
            - academic：用户问题涉及学术论文检索、论文阅读、文献综述、知识库查询、研究报告生成等
            - love：用户问题涉及恋爱、情感、人际关系、约会、表白、分手、婚姻等情感问题
            - general：不属于以上任何分类的普通通用问题
            
            只输出一个标签，不要输出任何其他内容。
            可选标签：code、academic、love、general
            """;

    public AgentRouter(ChatModel dashscopeChatModel) {
        this.chatModel = dashscopeChatModel;
    }

    /**
     * 根据用户输入识别意图，返回路由标签
     * @param userInput 用户输入
     * @return 路由标签：code / academic / love / general
     */
    public String route(String userInput) {
        if (!enabled) {
            log.info("Router disabled, fallback to general");
            return "general";
        }

        if (userInput == null || userInput.trim().isEmpty()) {
            return "general";
        }

        try {
            // 截取用户输入前 200 字，避免过长 prompt
            String truncatedInput = userInput.length() > 200
                    ? userInput.substring(0, 200) + "..."
                    : userInput;

            String result = ChatClient.builder(chatModel)
                    .build()
                    .prompt()
                    .system(ROUTER_PROMPT)
                    .user(truncatedInput)
                    .call()
                    .content();

            if (result == null) {
                log.warn("Router LLM returned null, fallback to general");
                return "general";
            }

            // 清理输出，提取标签
            String tag = result.trim().toLowerCase();

            // 兜底：如果输出包含多个词，尝试提取有效标签
            if (tag.contains("code")) return "code";
            if (tag.contains("academic")) return "academic";
            if (tag.contains("love")) return "love";
            if (tag.equals("general")) return "general";

            // 无法识别的输出，兜底
            log.warn("Router LLM returned unexpected tag: '{}', fallback to general", tag);
            return "general";

        } catch (Exception e) {
            log.error("Router LLM call failed: {}, fallback to general", e.getMessage());
            return "general";
        }
    }
}
