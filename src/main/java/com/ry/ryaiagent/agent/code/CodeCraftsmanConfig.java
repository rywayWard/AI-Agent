package com.ry.ryaiagent.agent.code;

import com.ry.ryaiagent.config.WorkspaceConfig;
import com.ry.ryaiagent.skill.PdfParseSkill;
import com.ry.ryaiagent.skill.PdfVectorStoreSkill;
import com.ry.ryaiagent.skill.ReferenceFormatSkill;
import com.ry.ryaiagent.tool.CodeExecutionTool;
import com.ry.ryaiagent.tool.FileReadTool;
import com.ry.ryaiagent.tool.FileWriteTool;
import com.ry.ryaiagent.tool.WebSearchTool;
import com.ry.ryaiagent.tools.TerminateTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 代码工匠 Agent 配置类
 * 负责加载 Prompt、注册专属工具、创建 Agent 实例
 *
 * 改造：工具注册不再硬编码 workspaceDir，改为通过 WorkspaceConfig 动态获取用户目录
 * 每次请求时根据 session 的 userId 动态创建工具实例
 */
@Configuration
@Slf4j
public class CodeCraftsmanConfig {

    @Value("${app.code-craftsman.model:qwen-plus}")
    private String model;

    @Value("${app.code-craftsman.temperature:0.3}")
    private double temperature;

    @Value("${app.code-craftsman.max-steps:10}")
    private int maxSteps;

    @Value("${app.code-craftsman.system-prompt-path:prompts/code-craftsman.txt}")
    private String systemPromptPath;

    @Value("${app.code-craftsman.tools.file-read-enabled:true}")
    private boolean fileReadEnabled;

    @Value("${app.code-craftsman.tools.file-write-enabled:true}")
    private boolean fileWriteEnabled;

    @Value("${app.code-craftsman.tools.code-execution-enabled:true}")
    private boolean codeExecutionEnabled;

    @Value("${app.code-craftsman.tools.web-search-enabled:true}")
    private boolean webSearchEnabled;

    @Value("${app.code-craftsman.sandbox.max-output-length:65536}")
    private int sandboxMaxOutputLength;

    @Value("${app.code-craftsman.sandbox.max-code-length:102400}")
    private int sandboxMaxCodeLength;

    @Value("${app.code-craftsman.file.max-size:1048576}")
    private int fileMaxSize;

    @Value("${app.code-craftsman.docker.enabled:true}")
    private boolean dockerEnabled;

    @Value("${app.code-craftsman.docker.timeout:30}")
    private int dockerTimeout;

    @Value("${app.code-craftsman.docker.image:code-craftsman-sandbox:latest}")
    private String dockerImage;

    @Value("${app.search.api-key:}")
    private String searchApiKey;

    private final WorkspaceConfig workspaceConfig;
    private final ReferenceFormatSkill referenceFormatSkill;
    private final PdfParseSkill pdfParseSkill;
    private final PdfVectorStoreSkill pdfVectorStoreSkill;

    public CodeCraftsmanConfig(WorkspaceConfig workspaceConfig, ReferenceFormatSkill referenceFormatSkill, PdfParseSkill pdfParseSkill, PdfVectorStoreSkill pdfVectorStoreSkill) {
        this.workspaceConfig = workspaceConfig;
        this.referenceFormatSkill = referenceFormatSkill;
        this.pdfParseSkill = pdfParseSkill;
        this.pdfVectorStoreSkill = pdfVectorStoreSkill;
    }

    /**
     * 加载代码工匠 System Prompt
     */
    @Bean("codeCraftsmanSystemPrompt")
    public String codeCraftsmanSystemPrompt() {
        String prompt = CodeCraftsmanAgent.loadPrompt(systemPromptPath);
        log.info("Code Craftsman system prompt loaded, length: {} chars", prompt.length());
        return prompt;
    }

    /**
     * 注册代码工匠专属工具集（默认用户=default，用于 Bean 初始化）
     * 运行时通过 createUserTools(userId) 动态创建
     */
    @Bean("codeCraftsmanTools")
    public ToolCallback[] codeCraftsmanTools() {
        return createUserTools(WorkspaceConfig.DEFAULT_USER_ID);
    }

    /**
     * 动态创建指定用户的工具集（每次请求时调用）
     * userId=null/空 → fallback 为 "default"
     */
    public ToolCallback[] createUserTools(String userId) {
        java.util.List<ToolCallback> toolList = new java.util.ArrayList<>();

        if (fileReadEnabled) {
            java.util.Collections.addAll(toolList, ToolCallbacks.from(new FileReadTool(userId, workspaceConfig)));
        }
        if (fileWriteEnabled) {
            java.util.Collections.addAll(toolList, ToolCallbacks.from(new FileWriteTool(userId, workspaceConfig)));
        }
        if (codeExecutionEnabled) {
            java.util.Collections.addAll(toolList, ToolCallbacks.from(new CodeExecutionTool(dockerEnabled, dockerImage, dockerTimeout, userId, workspaceConfig)));
        }
        if (webSearchEnabled) {
            java.util.Collections.addAll(toolList, ToolCallbacks.from(new WebSearchTool(searchApiKey)));
        }
        java.util.Collections.addAll(toolList, ToolCallbacks.from(referenceFormatSkill));
        java.util.Collections.addAll(toolList, ToolCallbacks.from(pdfParseSkill));
        java.util.Collections.addAll(toolList, ToolCallbacks.from(pdfVectorStoreSkill));
        java.util.Collections.addAll(toolList, ToolCallbacks.from(new TerminateTool()));

        log.debug("Code Craftsman tools created for userId={}: fileRead={}, fileWrite={}, codeExecution={}, webSearch={}",
                userId, fileReadEnabled, fileWriteEnabled, codeExecutionEnabled, webSearchEnabled);
        return toolList.toArray(new ToolCallback[0]);
    }

    /**
     * 创建代码工匠 Agent 实例（每次请求新建，保证状态隔离）
     */
    public CodeCraftsmanAgent createCodeCraftsmanAgent(ToolCallback[] tools, ChatModel chatModel, String systemPrompt) {
        return new CodeCraftsmanAgent(tools, chatModel, systemPrompt, temperature, maxSteps);
    }
}
