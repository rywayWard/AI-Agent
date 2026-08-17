package com.ry.ryaiagent.agent.academic;

import com.ry.ryaiagent.rag.AcademicKnowledgeBase;
import com.ry.ryaiagent.tool.research.KnowledgeBaseSearchTool;
import com.ry.ryaiagent.tool.research.PaperSearchTool;
import com.ry.ryaiagent.tool.research.PDFParseTool;
import com.ry.ryaiagent.tool.research.ReportGeneratorTool;
import com.ry.ryaiagent.tools.TerminateTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

/**
 * 学术研究员 Agent 配置类
 * 负责加载 Prompt、注册专属工具、创建 Agent 实例
 */
@Configuration
@Lazy
@Slf4j
public class AcademicConfig {

    @Value("${app.academic-researcher.workspace-dir:${user.dir}/workspace/academic-researcher}")
    private String workspaceDir;

    @Value("${app.academic-researcher.model:qwen-plus}")
    private String model;

    @Value("${app.academic-researcher.temperature:0.5}")
    private double temperature;

    @Value("${app.academic-researcher.max-steps:15}")
    private int maxSteps;

    @Value("${app.academic-researcher.system-prompt-path:prompts/academic-researcher.txt}")
    private String systemPromptPath;

    @Value("${app.academic-researcher.tools.paper-search-enabled:true}")
    private boolean paperSearchEnabled;

    @Value("${app.academic-researcher.tools.pdf-parse-enabled:true}")
    private boolean pdfParseEnabled;

    @Value("${app.academic-researcher.tools.report-generator-enabled:true}")
    private boolean reportGeneratorEnabled;

    @Value("${app.academic-researcher.tools.knowledge-base-search-enabled:true}")
    private boolean knowledgeBaseSearchEnabled;

    @Value("${app.academic-researcher.arxiv.enabled:true}")
    private boolean arxivEnabled;

    @Value("${app.academic-researcher.arxiv.base-url:http://export.arxiv.org/api/query}")
    private String arxivBaseUrl;

    @Value("${app.academic-researcher.arxiv.timeout:30}")
    private int arxivTimeout;

    @Value("${app.academic-researcher.pubmed.enabled:true}")
    private boolean pubmedEnabled;

    @Value("${app.academic-researcher.pubmed.base-url:https://eutils.ncbi.nlm.nih.gov/entrez/eutils}")
    private String pubmedBaseUrl;

    @Value("${app.academic-researcher.pubmed.api-key:}")
    private String pubmedApiKey;

    @Value("${app.academic-researcher.pubmed.timeout:30}")
    private int pubmedTimeout;

    @Value("${app.academic-researcher.semantic-scholar.enabled:true}")
    private boolean semanticScholarEnabled;

    @Value("${app.academic-researcher.semantic-scholar.base-url:https://api.semanticscholar.org/graph/v1}")
    private String semanticScholarBaseUrl;

    @Value("${app.academic-researcher.semantic-scholar.api-key:}")
    private String semanticScholarApiKey;

    @Value("${app.academic-researcher.semantic-scholar.timeout:30}")
    private int semanticScholarTimeout;

    @Value("${app.academic-researcher.vector-store.similarity-threshold:0.7}")
    private double similarityThreshold;

    @Value("${app.academic-researcher.vector-store.top-k:5}")
    private int topK;

    /**
     * 加载学术研究员 System Prompt
     */
    @Bean("academicResearcherSystemPrompt")
    public String academicResearcherSystemPrompt() {
        String prompt = AcademicResearcherAgent.loadPrompt(systemPromptPath);
        log.info("Academic Researcher system prompt loaded, length: {} chars", prompt.length());
        return prompt;
    }

    /**
     * 注册学术研究员专属工具集
     */
    @Bean("academicResearcherTools")
    public ToolCallback[] academicResearcherTools(AcademicKnowledgeBase academicKnowledgeBase) {
        java.util.List<ToolCallback> toolList = new java.util.ArrayList<>();

        if (paperSearchEnabled) {
            PaperSearchTool paperSearchTool = new PaperSearchTool(
                    arxivEnabled, arxivBaseUrl, arxivTimeout,
                    pubmedEnabled, pubmedBaseUrl, pubmedApiKey, pubmedTimeout,
                    semanticScholarEnabled, semanticScholarBaseUrl, semanticScholarApiKey, semanticScholarTimeout,
                    academicKnowledgeBase
            );
            java.util.Collections.addAll(toolList, ToolCallbacks.from(paperSearchTool));
        }
        if (pdfParseEnabled) {
            java.util.Collections.addAll(toolList, ToolCallbacks.from(new PDFParseTool(workspaceDir)));
        }
        if (reportGeneratorEnabled) {
            java.util.Collections.addAll(toolList, ToolCallbacks.from(new ReportGeneratorTool(workspaceDir)));
        }
        if (knowledgeBaseSearchEnabled) {
            KnowledgeBaseSearchTool knowledgeBaseSearchTool = new KnowledgeBaseSearchTool(
                    academicKnowledgeBase, similarityThreshold, topK
            );
            java.util.Collections.addAll(toolList, ToolCallbacks.from(knowledgeBaseSearchTool));
        }
        java.util.Collections.addAll(toolList, ToolCallbacks.from(new TerminateTool()));

        log.info("Academic Researcher tools registered: paperSearch={}, pdfParse={}, reportGenerator={}, knowledgeBaseSearch={}, terminate=true",
                paperSearchEnabled, pdfParseEnabled, reportGeneratorEnabled, knowledgeBaseSearchEnabled);
        return toolList.toArray(new ToolCallback[0]);
    }

    /**
     * 创建学术研究员 Agent 实例（每次请求新建，保证状态隔离）
     */
    public AcademicResearcherAgent createAcademicResearcherAgent(
            ToolCallback[] tools, ChatModel chatModel, String systemPrompt) {
        return new AcademicResearcherAgent(tools, chatModel, systemPrompt, temperature, maxSteps);
    }
}
