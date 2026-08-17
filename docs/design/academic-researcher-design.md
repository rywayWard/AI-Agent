# Academic Researcher Agent - 完整设计文档

## 一、Prompt 设计

### 文件路径
`src/main/resources/prompts/academic-researcher.txt`

### 核心原则
- **学术严谨性**：强制引用、多源校验、不确定声明、禁止编造
- **证据等级**：A（同行评审）→ B（预印本）→ C（综述）→ D（非正式）
- **RAG 策略**：本地优先 → 外部补充 → 合并去重 → 交叉验证

（完整 Prompt 内容见 `prompts/academic-researcher.txt`）

---

## 二、工具 Schema

详见 `docs/design/academic-researcher-tools-schema.md`

| 工具名                  | 用途         | 关键实现                                  |
| -------------------- | ---------- | ------------------------------------- |
| `searchPapers`       | 搜索学术论文     | arXiv API + PubMed API + Semantic Scholar |
| `parsePDF`           | 解析 PDF 论文  | Apache PDFBox + Grobid（可选）            |
| `generateReport`     | 生成 PDF 综述  | iText + Flexmark + Noto Sans SC 字体     |
| `searchKnowledgeBase` | 检索本地知识库    | PGVector + DashScope Embedding        |
| `doTerminate`        | 终止 Agent   | 复用 TerminateTool                      |

---

## 三、RAG 检索时序图

```
用户提问
  │
  ▼
searchKnowledgeBase (PGVector academic_vectors)
  │
  ├─ 结果充分？── 是 ──→ 使用本地结果（相似度阈值过滤）
  │
  └─ 结果不足 ──→ searchPapers (arXiv + PubMed API)
                    │
                    ▼
                  parsePDF (提取结构化内容)
                    │
                    ▼
                  Embedding + PGVector (幂等入库)
                    │
                    ▼
                  合并去重 + 交叉验证
                    │
                    ▼
                  generateReport (PDF 综述报告)
```

---

## 四、向量表结构定义

### 4.1 academic_vectors 表（PGVector）

```sql
-- 学术向量表
CREATE TABLE IF NOT EXISTS academic_vectors (
    id              UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    content         TEXT NOT NULL,                          -- 文档片段内容
    metadata        JSONB DEFAULT '{}',                    -- 元数据（JSON）
    embedding       vector(1536),                          -- 向量（DashScope text-embedding-v2, 1536维）
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,   -- 创建时间
    updated_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,   -- 更新时间

    -- 幂等键：基于论文标识 + 分块索引，防止重复入库
    CONSTRAINT uq_paper_chunk UNIQUE (
        (metadata->>'paperId'),
        (metadata->>'chunkIndex')
    )
);

-- 元数据字段说明
-- metadata JSONB 结构:
-- {
--   "paperId":       "arXiv:2301.01234" 或 "PMID:12345678",  -- 论文唯一标识
--   "chunkIndex":    0,                                       -- 分块索引（从0开始）
--   "title":         "Attention Is All You Need",            -- 论文标题
--   "authors":       "Vaswani et al.",                       -- 作者
--   "year":          2017,                                    -- 发表年份
--   "source":        "arxiv",                                 -- 来源：arxiv / pubmed / local
--   "evidenceLevel": "B",                                     -- 证据等级：A/B/C/D
--   "section":       "Introduction",                          -- 所属章节
--   "doi":           "10.1234/xxx",                           -- DOI（如果有）
--   "filePath":      "papers/attention.pdf",                  -- 原始文件路径
--   "totalChunks":   12                                       -- 该论文总分块数
-- }
```

### 4.2 索引定义

```sql
-- HNSW 向量索引（余弦相似度）
CREATE INDEX IF NOT EXISTS idx_academic_vectors_embedding
    ON academic_vectors USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);

-- 元数据索引（支持按来源、年份、证据等级过滤）
CREATE INDEX IF NOT EXISTS idx_academic_vectors_source
    ON academic_vectors ((metadata->>'source'));

CREATE INDEX IF NOT EXISTS idx_academic_vectors_year
    ON academic_vectors (((metadata->>'year')::int));

CREATE INDEX IF NOT EXISTS idx_academic_vectors_evidence
    ON academic_vectors ((metadata->>'evidenceLevel'));

CREATE INDEX IF NOT EXISTS idx_academic_vectors_paper_id
    ON academic_vectors ((metadata->>'paperId'));
```

### 4.3 幂等 Embedding 策略

```sql
-- 入库前检查：如果 paperId + chunkIndex 已存在，则跳过
-- 使用 ON CONFLICT DO NOTHING 实现幂等

INSERT INTO academic_vectors (content, metadata, embedding)
VALUES (?, ?, ?)
ON CONFLICT (
    (metadata->>'paperId'),
    (metadata->>'chunkIndex')
) DO NOTHING;
```

**幂等逻辑说明**：
1. **paperId**：arXiv 论文使用 `arXiv:XXXX.XXXXX`，PubMed 论文使用 `PMID:XXXXXXX`
2. **chunkIndex**：同一论文按分块顺序编号，从 0 开始
3. **UNIQUE 约束**：`(paperId, chunkIndex)` 组合唯一，确保同一论文的同一分块不会重复入库
4. **ON CONFLICT DO NOTHING**：重复入库时静默跳过，不报错

### 4.4 检索查询示例

```sql
-- 向量相似度搜索（Top-K）
SELECT id, content, metadata,
       1 - (embedding <=> :query_embedding) AS similarity
FROM academic_vectors
WHERE 1 - (embedding <=> :query_embedding) > :threshold
ORDER BY embedding <=> :query_embedding
LIMIT :top_k;
```

---

## 五、类设计

### 5.1 类图

```
com.ry.ryaiagent.agent.research
├── AcademicResearcherAgent.java      -- 学术研究员 Agent（继承 ToolCallAgent）
├── AcademicResearcherConfig.java      -- 配置类（加载 Prompt + 注册工具）
│
com.ry.ryaiagent.tool.research
├── PaperSearchTool.java               -- 论文搜索工具（arXiv + PubMed）
├── PDFParseTool.java                   -- PDF 解析工具（Apache PDFBox）
├── ReportGenerateTool.java             -- 报告生成工具（iText + Flexmark）
├── KnowledgeBaseSearchTool.java        -- 知识库检索工具（PGVector）
│
com.ry.ryaiagent.rag
├── AcademicVectorStoreConfig.java      -- 学术向量存储配置
├── AcademicDocumentLoader.java         -- 学术文档加载器（PDF → 分块 → 入库）
├── AcademicEmbeddingService.java       -- Embedding 服务（幂等入库）
```

### 5.2 AcademicResearcherAgent 核心设计

```java
public class AcademicResearcherAgent extends ToolCallAgent {

    // 事件类型常量（复用 CodeCraftsmanAgent 的 7 种事件类型）
    public static final String EVENT_THINKING = "thinking";
    public static final String EVENT_TOOL_CALL = "tool_call";
    public static final String EVENT_TOOL_RESULT = "tool_result";
    public static final String EVENT_ANSWER = "answer";
    public static final String EVENT_STEP = "step";
    public static final String EVENT_DONE = "done";
    public static final String EVENT_ERROR = "error";

    // 自定义 ChatOptions（temperature=0.5，学术研究需要适度创造性）
    private final ChatOptions customChatOptions;

    // 构造函数：注册工具 + 设置 Prompt + 初始化 ChatClient
    public AcademicResearcherAgent(ToolCallback[] tools, ChatModel chatModel, String systemPrompt) {
        super(tools);
        this.setName("academicResearcher");
        this.setSystemPrompt(systemPrompt);
        this.setNextStepPrompt("..."); // 学术研究专用 Next Step Prompt
        this.setMaxSteps(15);          // 学术研究步骤较多，允许更多轮次
        this.customChatOptions = DashScopeChatOptions.builder()
                .withInternalToolExecutionEnabled(false)
                .withTemperature(0.5)  // 适度创造性
                .build();
        // 初始化 ChatClient
        ChatClient chatClient = ChatClient.builder(chatModel)
                .defaultAdvisors(new MyLoggerAdvisor())
                .build();
        this.setChatClient(chatClient);
    }

    // 流式执行：runFlux()，复用 CodeCraftsmanAgent 的 SSE 事件流模式
    public Flux<String> runFlux(String userPrompt) { ... }
}
```

### 5.3 AcademicResearcherConfig 配置类

```java
@Configuration
@Slf4j
public class AcademicResearcherConfig {

    @Value("${app.academic-researcher.workspace-dir:${user.dir}/workspace/academic-researcher}")
    private String workspaceDir;

    @Value("${app.academic-researcher.arxiv.enabled:true}")
    private boolean arxivEnabled;

    @Value("${app.academic-researcher.pubmed.enabled:true}")
    private boolean pubmedEnabled;

    @Value("${app.academic-researcher.semantic-scholar.api-key:}")
    private String semanticScholarApiKey;

    @Bean("academicResearcherSystemPrompt")
    public String academicResearcherSystemPrompt() { ... }

    @Bean("academicResearcherTools")
    public ToolCallback[] academicResearcherTools(
            VectorStore academicVectorStore,
            EmbeddingModel dashscopeEmbeddingModel
    ) {
        PaperSearchTool paperSearchTool = new PaperSearchTool(arxivEnabled, pubmedEnabled, semanticScholarApiKey);
        PDFParseTool pdfParseTool = new PDFParseTool(workspaceDir);
        ReportGenerateTool reportGenerateTool = new ReportGenerateTool(workspaceDir);
        KnowledgeBaseSearchTool knowledgeBaseSearchTool = new KnowledgeBaseSearchTool(academicVectorStore, dashscopeEmbeddingModel);
        TerminateTool terminateTool = new TerminateTool();

        return ToolCallbacks.from(
                paperSearchTool,
                pdfParseTool,
                reportGenerateTool,
                knowledgeBaseSearchTool,
                terminateTool
        );
    }
}
```

---

## 六、application.yml 配置扩展

```yaml
# 学术研究员 Agent 配置
app:
  academic-researcher:
    workspace-dir: ${user.dir}/workspace/academic-researcher
    arxiv:
      enabled: true
      base-url: http://export.arxiv.org/api/query
      timeout: 30
    pubmed:
      enabled: true
      base-url: https://eutils.ncbi.nlm.nih.gov/entrez/eutils
      api-key: ${PUBMED_API_KEY:}
      timeout: 30
    semantic-scholar:
      api-key: ${SEMANTIC_SCHOLAR_API_KEY:}
    vector-store:
      table-name: academic_vectors
      dimensions: 1536
      distance-type: COSINE_DISTANCE
      index-type: HNSW
      similarity-threshold: 0.7
      top-k: 5
    report:
      template-dir: ${user.dir}/workspace/academic-researcher/templates
      font-path: ${user.dir}/workspace/academic-researcher/fonts/NotoSansSC-Regular.ttf
```

---

## 七、与代码工匠 Agent 的对比

| 维度         | 代码工匠 Agent       | 学术研究员 Agent             |
| ---------- | --------------- | ---------------------- |
| temperature | 0.3（低随机性）      | 0.5（适度创造性）            |
| maxSteps   | 10              | 15（研究步骤更多）            |
| 核心工具       | readFile, writeFile, executeCode, searchStackOverflow | searchPapers, parsePDF, generateReport, searchKnowledgeBase |
| RAG        | 无               | PGVector academic_vectors |
| 输出格式       | 代码 + 测试用例      | 学术综述 PDF + 引用          |
| 安全约束       | 沙箱执行、路径限制      | 禁止编造引用、强制引用来源         |
| SSE 事件流    | 7 种事件类型         | 复用相同 7 种事件类型            |
