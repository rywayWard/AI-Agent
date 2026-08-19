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
            // 优先匹配组合标签
            if (tag.contains("code+academic") || tag.contains("academic+code")
                    || (tag.contains("code") && tag.contains("academic"))) return "code+academic";
            // ★ academic 优先于 code 检查，防止"生成PDF报告"等学术需求被误判为 code
            if (tag.contains("academic")) return "academic";
            if (tag.contains("love")) return "love";
            if (tag.contains("code")) return "code";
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
