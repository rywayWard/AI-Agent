package com.ry.ryaiagent.agent.academic;

import com.ry.ryaiagent.config.WorkspaceConfig;
import com.ry.ryaiagent.rag.AcademicKnowledgeBase;
import com.ry.ryaiagent.skill.ClearSessionVectorDocsSkill;
import com.ry.ryaiagent.skill.PdfParseSkill;
import com.ry.ryaiagent.skill.PdfVectorStoreSkill;
import com.ry.ryaiagent.skill.ReferenceFormatSkill;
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
 * 学术研究员 Agent 配置类（多用户隔离版）
 * 工具注册通过 WorkspaceConfig 动态获取用户目录
 */
@Configuration
@Lazy
@Slf4j
public class AcademicConfig {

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

    @Value("${app.academic-researcher.openalex.enabled:true}")
    private boolean openalexEnabled;

    @Value("${app.academic-researcher.openalex.base-url:https://api.openalex.org}")
    private String openalexBaseUrl;

    @Value("${app.academic-researcher.openalex.mailto:}")
    private String openalexMailto;

    @Value("${app.academic-researcher.vector-store.similarity-threshold:0.7}")
    private double similarityThreshold;

    @Value("${app.academic-researcher.vector-store.top-k:5}")
    private int topK;

    private final WorkspaceConfig workspaceConfig;
    private final ReferenceFormatSkill referenceFormatSkill;
    private final PdfParseSkill pdfParseSkill;
    private final PdfVectorStoreSkill pdfVectorStoreSkill;
    private final ClearSessionVectorDocsSkill clearSessionVectorDocsSkill;

    public AcademicConfig(WorkspaceConfig workspaceConfig, ReferenceFormatSkill referenceFormatSkill,
                          PdfParseSkill pdfParseSkill, PdfVectorStoreSkill pdfVectorStoreSkill,
                          ClearSessionVectorDocsSkill clearSessionVectorDocsSkill) {
        this.workspaceConfig = workspaceConfig;
        this.referenceFormatSkill = referenceFormatSkill;
        this.pdfParseSkill = pdfParseSkill;
        this.pdfVectorStoreSkill = pdfVectorStoreSkill;
        this.clearSessionVectorDocsSkill = clearSessionVectorDocsSkill;
    }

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
     * 注册学术研究员专属工具集（默认用户=default，用于 Bean 初始化）
     */
    @Bean("academicResearcherTools")
    public ToolCallback[] academicResearcherTools(AcademicKnowledgeBase academicKnowledgeBase) {
        return createUserTools(WorkspaceConfig.DEFAULT_USER_ID, academicKnowledgeBase);
    }

    /**
     * 动态创建指定用户的工具集
     */
    public ToolCallback[] createUserTools(String userId, AcademicKnowledgeBase academicKnowledgeBase) {
        java.util.List<ToolCallback> toolList = new java.util.ArrayList<>();

        if (paperSearchEnabled) {
            PaperSearchTool paperSearchTool = new PaperSearchTool(
                    arxivEnabled, arxivBaseUrl, arxivTimeout,
                    pubmedEnabled, pubmedBaseUrl, pubmedApiKey, pubmedTimeout,
                    openalexEnabled, openalexBaseUrl, openalexMailto,
                    academicKnowledgeBase
            );
            java.util.Collections.addAll(toolList, ToolCallbacks.from(paperSearchTool));
        }
        if (pdfParseEnabled) {
            java.util.Collections.addAll(toolList, ToolCallbacks.from(new PDFParseTool(userId, workspaceConfig)));
        }
        if (reportGeneratorEnabled) {
            java.util.Collections.addAll(toolList, ToolCallbacks.from(new ReportGeneratorTool(userId, workspaceConfig)));
        }
        if (knowledgeBaseSearchEnabled) {
            KnowledgeBaseSearchTool knowledgeBaseSearchTool = new KnowledgeBaseSearchTool(
                    academicKnowledgeBase, similarityThreshold, topK
            );
            java.util.Collections.addAll(toolList, ToolCallbacks.from(knowledgeBaseSearchTool));
        }
        java.util.Collections.addAll(toolList, ToolCallbacks.from(referenceFormatSkill));
        java.util.Collections.addAll(toolList, ToolCallbacks.from(pdfParseSkill));
        java.util.Collections.addAll(toolList, ToolCallbacks.from(pdfVectorStoreSkill));
        java.util.Collections.addAll(toolList, ToolCallbacks.from(clearSessionVectorDocsSkill));
        java.util.Collections.addAll(toolList, ToolCallbacks.from(new TerminateTool()));

        log.debug("Academic Researcher tools created for userId={}", userId);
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
