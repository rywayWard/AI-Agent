# ry-ai-agent 项目全景架构文档

> 基于 Spring Boot 3.4.4 + Spring AI 1.0.0 + DashScope（qwen-plus）的多 Agent AI 系统
> 全量 Java 类 72 个 | 生成日期 2026-08-23

---

## 一、项目整体分层架构

```
┌──────────────────────────────────────────────────────────────────────┐
│                        Vue 3 前端 (Vite + TypeScript)                │
│          ChatView.vue / Sidebar.vue / ChatWindow.vue ...            │
└───────────────────────────────┬──────────────────────────────────────┘
                                │ HTTP / SSE (EventSource)
                                ▼
┌──────────────────────────────────────────────────────────────────────┐
│                         Controller 层（6 个）                        │
│  RouterAgentController  ─ 主入口，意图路由 + SSE 分发                │
│  AgentController        ─ 代码工匠 / 学术研究员直达                  │
│  AiController           ─ 恋爱大师 / YuManus 遗留入口               │
│  AuthController         ─ JWT 登录 / 注册 / 用户管理                 │
│  SessionController      ─ 会话 CRUD（按 userId 隔离）                │
│  FileUploadController   ─ PDF 上传（Workspace 隔离）                 │
└───────────────────────────────┬──────────────────────────────────────┘
                                │
                                ▼
┌──────────────────────────────────────────────────────────────────────┐
│                     Security & Filter 层                             │
│  JwtAuthenticationFilter → RateLimitFilter → SecurityConfig         │
│  SecurityErrorSanitizer · JwtUtil · JwtAuthenticationEntryPoint     │
└───────────────────────────────┬──────────────────────────────────────┘
                                │
                                ▼
┌──────────────────────────────────────────────────────────────────────┐
│                    Agent 层（4 个智能体 + 路由 + 编排）              │
│                                                                      │
│  ┌─────────────┐  ┌──────────────────┐  ┌────────────────┐         │
│  │  AgentRouter │  │ AgentOrchestrator│  │   LoveApp      │         │
│  │ (意图分类)   │  │ (多Agent协作)    │  │  (恋爱大师)     │         │
│  └──────┬──────┘  └────────┬─────────┘  └───────┬────────┘         │
│         │                   │                      │                  │
│  ┌──────▼──────┐  ┌────────▼─────────┐           │                  │
│  │ YuManusAgent│  │AcademicResearcher │  CodeCraftsman│              │
│  │ (通用万能)   │  │Agent (学术研究员) │  Agent (代码工匠)│           │
│  └─────────────┘  └──────────────────┘  └──────────────┘            │
│                                                                      │
│  继承链: BaseAgent → ReActAgent → ToolCallAgent                     │
│         ├── YuManusAgent                                            │
│         ├── AcademicResearcherAgent                                  │
│         └── CodeCraftsmanAgent                                      │
│  状态枚举: AgentState { IDLE, RUNNING, FINISHED, ERROR }            │
│  工具格式化: ToolResultFormatter                                     │
└───────────────────────────────┬──────────────────────────────────────┘
                                │
                                ▼
┌──────────────────────────────────────────────────────────────────────┐
│                    Tool / Skill 层（18 个工具 + 4 个 Skill）         │
│                                                                      │
│  代码工匠工具:          学术研究员工具:          通用工具:           │
│  ├─ FileReadTool       ├─ PaperSearchTool        ├─ TerminateTool    │
│  ├─ FileWriteTool      ├─ PDFParseTool           ├─ ReferenceFormat  │
│  ├─ CodeExecutionTool  ├─ ReportGeneratorTool    │   Skill           │
│  └─ WebSearchTool      ├─ KnowledgeBaseSearchTool├─ PdfParseSkill    │
│                        └─ (同左4个Skill)          ├─ PdfVectorStore   │
│  安全策略:                                       │   Skill           │
│  └─ SandboxSecurityPolicy                         └─ ClearSession    │
│                                                      VectorDocsSkill │
│                                                                      │
│  遗留工具包 (tools/):                                                │
│  FileOperationTool · PDFGenerationTool · ResourceDownloadTool        │
│  TerminalOperationTool · WebScrapingTool · ToolRegistration          │
└───────────────────────────────┬──────────────────────────────────────┘
                                │
                                ▼
┌──────────────────────────────────────────────────────────────────────┐
│                      RAG / 向量库层                                   │
│                                                                      │
│  LoveApp RAG (双通道):                  Academic RAG:                │
│  ├─ loveAppVectorStore (@Primary)       ├─ academicVectorStore       │
│  │   表: love_app_vectors (1536d)       │   表: academic_vectors     │
│  ├─ loveAppRagCloudAdvisor (DashScope)  │   (1536d, COSINE, HNSW)  │
│  │   云知识库 index=恋爱大师            │                            │
│  ├─ LoveAppDocumentLoader               ├─ AcademicKnowledgeBase     │
│  ├─ MyKeywordEnricher                   │   (search/ingest/delete)  │
│  ├─ MyTokenTextSplitter                 │                            │
│  └─ QueryRewriter                       └─ session 隔离过滤         │
└───────────────────────────────┬──────────────────────────────────────┘
                                │
                                ▼
┌──────────────────────────────────────────────────────────────────────┐
│                   Service / Repository 层                             │
│  SessionService (JdbcTemplate)    AppUserRepository (JdbcTemplate)   │
│  UserService (BCrypt + ApplicationRunner 自动建 admin)               │
│  PostgresChatMemoryRepository (session_message 表, 20 消息窗口)     │
└───────────────────────────────┬──────────────────────────────────────┘
                                │
                                ▼
┌──────────────────────────────────────────────────────────────────────┐
│                     Infrastructure 层                                │
│                                                                      │
│  ┌───────────────┐  ┌──────────────┐  ┌────────────────────────┐   │
│  │ PostgreSQL    │  │ DashScope    │  │ 高德地图 MCP           │   │
│  │ (RDS + pgvec) │  │ (qwen-plus   │  │ @amap/amap-maps-mcp   │   │
│  │              │  │  text-embed   │  │ -server@0.0.8         │   │
│  │ agent_session │  │  -v2)        │  │ (npx 启动)            │   │
│  │ session_msg   │  │              │  │                        │   │
│  │ app_user      │  │              │  │                        │   │
│  │ *_vectors     │  │              │  │                        │   │
│  └───────────────┘  └──────────────┘  └────────────────────────┘   │
│                                                                      │
│  ┌───────────────┐  ┌──────────────┐  ┌────────────────────────┐   │
│  │ Workspace     │  │ Flyway       │  │ 定时任务               │   │
│  │ Config        │  │ V1-V5        │  │ WorkspaceCleanup       │   │
│  │ (用户隔离)    │  │ (Schema迁移) │  │ SessionResourceClean   │   │
│  └───────────────┘  └──────────────┘  └────────────────────────┘   │
└──────────────────────────────────────────────────────────────────────┘
```

---

## 二、模块职责与依赖关系

### 2.1 完整包结构 & 核心类清单

| 包路径 | 核心类 | 职责 |
|---|---|---|
| `com.ry.ryaiagent` | `RyAiAgentApplication` | Spring Boot 启动入口 |
| **agent** | `BaseAgent`, `ReActAgent`, `ToolCallAgent`, `ToolResultFormatter`, `YuManus`(deprecated) | Agent 抽象层：SSE 事件、ReAct 循环、工具调用 |
| **agent.model** | `AgentState` | Agent 状态枚举 |
| **agent.manus** | `YuManusAgent` | 通用万能 Agent（Fallback + 地图 MCP） |
| **agent.academic** | `AcademicResearcherAgent`, `AcademicConfig` | 学术研究员 Agent + 工具注册配置 |
| **agent.code** | `CodeCraftsmanAgent`, `CodeCraftsmanConfig` | 代码工匠 Agent + 工具注册配置 |
| **agent.router** | `AgentRouter`, `AgentOrchestrator` | 意图路由 + 多 Agent 协作编排 |
| **app** | `LoveApp` | 恋爱大师 Agent（ChatClient + Advisor 链） |
| **controller** | `RouterAgentController`, `AgentController`, `AiController`, `AuthController`, `SessionController`, `FileUploadController` | HTTP/SSE 入口，请求分发 |
| **config** | `SecurityConfig`, `WorkspaceConfig` | 安全过滤链、多租户工作空间 |
| **security** | `JwtAuthenticationFilter`, `JwtUtil`, `RateLimitFilter`, `SecurityErrorSanitizer`, `JwtAuthenticationEntryPoint` | JWT 认证、速率限制、错误脱敏 |
| **advisor** | `AuthCheckAdvisor`, `MyLoggerAdvisor`, `ReReaddingAdvisor`, `SensitiveWordAdvisor` | Spring AI Advisor 链（认证检查、日志、Re2、敏感词） |
| **rag** | `AcademicKnowledgeBase`, `AcademicVectorStoreConfig`, `LoveAppVectorStoreConfig`, `LoveAppRagCloudAdvisorConfig`, `LoveAppRagCustomAdvisorFactory`, `LoveAppContextualQueryAugmenterFactory`, `LoveAppDocumentLoader`, `MyKeywordEnricher`, `MyTokenTextSplitter`, `QueryRewriter` | 向量检索、RAG 增强、文档加载与切片 |
| **tool** | `CodeExecutionTool`, `FileReadTool`, `FileWriteTool`, `WebSearchTool` | 代码工匠专属工具（多用户隔离） |
| **tool.research** | `PaperSearchTool`, `PDFParseTool`, `ReportGeneratorTool`, `KnowledgeBaseSearchTool` | 学术研究员专属工具 |
| **tool.security** | `SandboxSecurityPolicy` | 代码沙箱静态安全检查 + Docker 安全参数 |
| **tools** | `FileOperationTool`, `PDFGenerationTool`, `ResourceDownloadTool`, `TerminalOperationTool`, `TerminateTool`, `ToolRegistration`, `WebScrapingTool` | 遗留工具集（ToolRegistration 统一注册，部分已废弃） |
| **skill** | `ClearSessionVectorDocsSkill`, `PdfParseSkill`, `PdfVectorStoreSkill`, `ReferenceFormatSkill` | 可复用 Skill（@Component + @Tool，跨 Agent 共享） |
| **chatmemory** | `FileBasedChatMemory`(废弃), `PostgresChatMemoryRepository` | 对话记忆持久化 |
| **service** | `SessionService`, `UserService` | 会话管理 + 用户管理（JdbcTemplate） |
| **repository** | `AppUserRepository` | 用户数据访问（JdbcTemplate） |
| **entity** | `AppUser`, `UserRole` | 用户实体 + 角色枚举 |
| **dto** | `AcademicRequest`, `AcademicResponse`, `ChatSseRequest`, `CodeRequest`, `CodeResponse`, `FileAttachmentDTO` | 请求/响应数据传输对象 |
| **constant** | `FileConstant` | 文件路径常量 |
| **schedule** | `WorkspaceCleanupSchedule` | 临时文件定时清理（每天 03:00） |
| **task** | `SessionResourceCleanTask` | 过期会话资源清理（每天 02:00） |

### 2.2 模块间依赖关系

```
Controller 层
  ├──→ AgentRouter (意图分类，调 LLM)
  ├──→ AgentOrchestrator (多 Agent 协作)
  │       ├──→ AcademicResearcherAgent
  │       └──→ CodeCraftsmanAgent
  ├──→ LoveApp (独立 ChatClient)
  ├──→ SessionService (会话 CRUD)
  ├──→ UserService (用户认证)
  └──→ WorkspaceConfig (路径校验)

Agent 层
  ├──→ Config (AcademicConfig / CodeCraftsmanConfig 创建工具集)
  │       ├──→ Tool 层 (各工具实例)
  │       ├──→ Skill 层 (共享 Skill Bean)
  │       └──→ WorkspaceConfig (用户隔离)
  ├──→ RAG 层 (AcademicKnowledgeBase / 向量存储)
  ├──→ SessionService (历史消息加载)
  └──→ ChatMemory (PostgresChatMemoryRepository)

Tool 层
  ├──→ WorkspaceConfig (路径隔离 + 校验)
  ├──→ SandboxSecurityPolicy (代码安全)
  ├──→ AcademicKnowledgeBase (向量操作)
  └──→ 外部 API (arXiv / OpenAlex / PubMed / StackExchange)

Security 层
  ├──→ UserService (用户验证)
  ├──→ JwtUtil (Token 生成/验证)
  └──→ SecurityErrorSanitizer (错误脱敏)

Infrastructure
  ├──→ PostgreSQL + pgvector (JdbcTemplate)
  ├──→ DashScope (ChatClient / Embedding)
  ├──→ MCP Client (高德地图)
  └──→ Flyway (V1-V5 Schema 迁移)
```

### 2.3 关键设计模式

| 模式 | 应用位置 | 说明 |
|---|---|---|
| **Per-Request Agent** | `AcademicConfig.createAcademicResearcherAgent()`, `CodeCraftsmanConfig.createCodeCraftsmanAgent()` | 每次请求新建 Agent 实例，保证状态隔离 |
| **ReAct** | `ReActAgent.step()` → `think()` + `act()` 循环 | 推理-行动交替直到 maxSteps 或 Terminate |
| **手动工具执行** | `ToolCallAgent` 设置 `internalToolExecutionEnabled=false` | 禁用 Spring AI 自动执行，手动调 `toolCallingManager.executeToolCalls()` |
| **SSE 事件流** | `Flux.create()` + `FluxSink` + `Schedulers.boundedElastic()` | 7 种事件类型：thinking/tool_call/tool_result/step/answer/done/error |
| **双向量库** | `loveAppVectorStore`(@Primary) + `academicVectorStore`(@Qualifier) | 恋爱大师用本地 + 云知识库，学术用 session 隔离 |
| **ObjectProvider 延迟注入** | `AgentController`, `AgentOrchestrator` | RDS 不可用时容错启动 |
| **Workspace 多租户隔离** | `WorkspaceConfig.getUserWorkspacePath(userId, agentType)` | 文件工具按 userId 隔离目录，防路径穿越 |

---

## 三、所有智能体及其定位

| 智能体 | 类名 | 定位 | 模型 | 温度 | 最大步数 | 工具集 |
|---|---|---|---|---|---|---|
| **恋爱大师** | `LoveApp` | 情感咨询，非 ReAct 模式，走 ChatClient Advisor 链 | qwen-plus | 默认 | — | 无（纯对话 + RAG） |
| **学术研究员** | `AcademicResearcherAgent` | 论文检索、PDF 解析、向量入库、学术报告生成 | qwen-plus | 0.5 | 15 | PaperSearch, PDFParse, ReportGenerator, KnowledgeBaseSearch, ReferenceFormatSkill, PdfParseSkill, PdfVectorStoreSkill, ClearSessionVectorDocsSkill, TerminateTool |
| **代码工匠** | `CodeCraftsmanAgent` | 代码编写、文件读写、代码执行、Stack Overflow 搜索 | qwen-plus | 0.3 | 10 | FileRead, FileWrite, CodeExecution, WebSearch, ReferenceFormatSkill, PdfParseSkill, PdfVectorStoreSkill, TerminateTool |
| **通用万能** | `YuManusAgent` | 通用 Fallback Agent，唯一加载高德地图 MCP 工具 | qwen-plus | 默认 | 默认 | TerminateTool + amap MCP 工具集 |
| **意图路由器** | `AgentRouter` | 不是独立 Agent，调 LLM 分类意图标签 | qwen-plus | — | — | — |
| **协作编排器** | `AgentOrchestrator` | 不是独立 Agent，串行编排 code+academic 协作 | — | — | — | — |

### 3.1 意图路由标签

```
用户输入 → AgentRouter.route()
           ↓ LLM 分类
    ┌──────┬──────────┬───────┬───────────────┬─────────┐
    │ code │ academic │ love  │ code+academic │ general │
    │      │          │       │               │         │
    ▼      ▼          ▼       ▼               ▼
  代码工匠  学术研究员  恋爱大师  Orchestrator    YuManus
                            (串行协作)
```

### 3.2 多 Agent 协作流程（code+academic）

```
用户问题
  │
  ├─ Phase 1: AcademicResearcherAgent
  │     think → searchPapers → parsePDF → generateReport
  │     产出: 学术研究报告
  │
  ├─ handoff 事件（前端渲染"接力"标识）
  │
  └─ Phase 2: CodeCraftsmanAgent
        接收: 学术输出 + 原始问题
        think → readFile → writeFile → executeCode
        产出: 代码实现
```

---

## 四、外部依赖清单

### 4.1 Maven 依赖

| 依赖 | 版本 | 用途 |
|---|---|---|
| `spring-boot-starter-parent` | 3.4.4 | Spring Boot 基础框架 |
| `spring-ai-bom` | 1.0.0 | Spring AI 版本管理 |
| `spring-ai-alibaba-bom` | 1.0.0.2 | 阿里云 Spring AI 版本管理 |
| `spring-ai-alibaba-starter-dashscope` | BOM | DashScope 模型调用（qwen-plus / text-embedding-v2） |
| `spring-ai-pgvector-store` | BOM | PGVector 向量存储 |
| `spring-ai-starter-mcp-client` | BOM | MCP 客户端（高德地图） |
| `spring-ai-advisors-vector-store` | BOM | 向量检索 Advisor |
| `spring-ai-markdown-document-reader` | BOM | Markdown 文档加载 |
| `spring-boot-starter-web` | BOM | Web 框架 |
| `spring-boot-starter-jdbc` | BOM | JDBC 数据库访问 |
| `spring-boot-starter-security` | BOM | Spring Security |
| `flyway-core` + `flyway-database-postgresql` | BOM | 数据库 Schema 迁移 |
| `postgresql` | BOM (runtime) | PostgreSQL JDBC 驱动 |
| `hutool-all` | 5.8.38 | 工具类库（HTTP、文件、JSON） |
| `knife4j-openapi3-jakarta-spring-boot-starter` | 4.4.0 | API 文档（生产可关闭） |
| `dashscope-sdk-java` | 2.19.1 | DashScope 原生 SDK |
| `jsonschema-generator` | 4.38.0 | 结构化输出 JSON Schema 生成 |
| `kryo` | 5.6.2 | 对话记忆序列化（FileBasedChatMemory 用） |
| `jsoup` | 1.19.1 | HTML 解析（WebSearchTool 技能提取） |
| `pdfbox` | 3.0.4 | PDF 解析（PdfParseSkill / PDFParseTool） |
| `itext-core` + `font-asian` | 9.1.0 | PDF 生成（ReportGeneratorTool / PDFGenerationTool） |
| `mcp` (io.modelcontextprotocol.sdk) | 0.8.1 | MCP SDK |
| `jjwt-api/impl/jackson` | 0.12.6 | JWT Token 生成与验证 |
| `lombok` | 1.18.36 | 注解简化 |

### 4.2 外部服务依赖

| 服务 | 接入方式 | 用途 | 密钥/配置 |
|---|---|---|---|
| **阿里云 DashScope** | Spring AI ChatClient / Embedding | qwen-plus 对话 + text-embedding-v2 向量化 | `DASHSCOPE_API_KEY` |
| **阿里云 RDS PostgreSQL** | JDBC + pgvector | 会话/消息持久化 + 向量存储 | `SPRING_DATASOURCE_URL/USERNAME/PASSWORD` |
| **高德地图 MCP** | `npx -y @amap/amap-maps-mcp-server@0.0.8` | 地理编码、天气查询、路线规划 | `AMAP_MAPS_API_KEY` |
| **OpenAlex API** | HTTP (Hutool) | 学术论文检索（免费，polite pool 10 RPS） | `mailto=` 参数 |
| **arXiv API** | HTTP (Hutool) | 论文元数据检索 + 参考文献格式化 | 无需 Key |
| **PubMed API** | HTTP (Hutool) | 生物医学论文检索 | 可选 API Key |
| **Stack Exchange API** | HTTP (Hutool) | Stack Overflow 技术问答搜索 | 免费，无 Key |
| **SearchAPI** (可选) | HTTP | Web 搜索 Fallback | `app.search.api-key` |

### 4.3 数据库 Schema（Flyway V1-V5）

| 表名 | 迁移版本 | 用途 |
|---|---|---|
| `agent_session` | V1 | 会话管理（session_id, agent_type, title, user_id, is_deleted） |
| `session_message` | V1 | 消息存储（session_id, role, content, created_at） |
| `pgvector 扩展` | V2 | `CREATE EXTENSION vector`（需高权限账号） |
| `love_app_vectors` | V3 | 恋爱大师向量表（1536d, COSINE, HNSW） |
| `academic_vectors` | V3 | 学术研究员向量表（1536d, COSINE, HNSW） |
| `agent_session.user_id` | V4 | 多租户用户隔离字段 |
| `app_user` | V5 | 用户表（id UUID, username, password_hash, role, created_at） |

### 4.4 前端依赖

| 框架 | 用途 |
|---|---|
| Vue 3 + Vite | 前端框架 + 构建工具 |
| TypeScript | 类型安全 |
| SSE (EventSource) | 流式接收 Agent 事件 |

---

## 五、项目启动入口 & 第一条请求链路

### 5.1 启动入口

```
RyAiAgentApplication.main()
  │
  ├── @SpringBootApplication 扫描 com.ry.ryaiagent
  │
  ├── Flyway 自动执行 V1-V5 迁移
  │
  ├── UserService (ApplicationRunner) 自动创建 admin 账号
  │
  ├── @Lazy Bean 延迟初始化：
  │   ├── LoveApp (@Lazy)
  │   ├── AcademicKnowledgeBase (@Lazy)
  │   ├── AcademicVectorStoreConfig (@Lazy)
  │   ├── LoveAppVectorStoreConfig (@Lazy) → 加载 Markdown 文档 + 切片 + 向量化
  │   └── AcademicConfig (@Lazy)
  │
  ├── MCP Client 启动 amap-maps 连接 (npx)
  │     └── 容错: MCP_ENABLED=false 可跳过
  │
  └── SecurityConfig 注册 Filter 链：
        JwtAuthenticationFilter → RateLimitFilter
```

### 5.2 前端第一条请求完整链路（以主入口为例）

```
前端 ChatView.vue
  │  用户输入 "帮我搜索 Transformer 相关论文"
  │  POST /api/router/chat/sse
  │  Body: { message, sessionId, attachments }
  │  Header: Authorization: Bearer <jwt>
  │
  ▼
[1] JwtAuthenticationFilter
  │  从 Header 或 ?token= 提取 JWT
  │  JwtUtil.validateToken() → 设置 SecurityContext
  │
[2] RateLimitFilter
  │  检查该 userId 60s 窗口内请求次数 ≤ 30
  │  超限返回 429
  │
[3] RouterAgentController.chatSse()
  │  解析 ChatSseRequest
  │  resolveUserId() 从 Session 获取当前用户
  │  saveMessage(user, sessionId) → session_message 表
  │
[4] AgentRouter.route(message)
  │  调用 LLM 分类意图
  │  返回标签: "academic"
  │
[5] switch (tag) → "academic" 分支
  │  ├── AcademicConfig.createUserTools(userId, academicKnowledgeBase)
  │  │     创建用户隔离的工具实例 (PaperSearchTool, PDFParseTool, ...)
  │  ├── AcademicConfig.createAcademicResearcherAgent(tools, chatModel, systemPrompt)
  │  │     每次请求新建 Agent 实例
  │  ├── loadHistoryMessages(sessionId) → 注入 messageList
  │  ├── buildMessageWithAttachments() → 附件提示注入
  │  └── agent.runFlux(message) → 返回 Flux<ServerSentEvent>
  │
[6] AcademicResearcherAgent.runFlux()
  │  Flux.create(sink -> Schedulers.boundedElastic().schedule(() -> {
  │    while (currentStep < maxSteps && !cancelled) {
  │      thinkForStream(sink, step)   → push "thinking" 事件
  │      │                              push "tool_call" 事件
  │      if (no tool call) break;
  │      actForStream(sink, step)     → 手动执行工具
  │      │                              push "tool_result" 事件
  │    }
  │    push "answer" 事件 (最终回答)
  │    push "done" 事件
  │  }))
  │
[7] SSE 事件流推送至前端
  │  EventSource 逐条接收 JSON 事件
  │  前端按 type 渲染：
  │    thinking  → 思考气泡
  │    tool_call → 工具调用卡片
  │    tool_result → 工具结果卡片
  │    answer   → 最终回答（写入 session_message）
  │    done     → 结束标识
  │
[8] 后端 doOnComplete 回调
  │  saveMessage(assistant, sessionId) → 只存 answer 类型
  │  异步 generateTitleByLLM() → 首条消息时生成对话标题
  │
  ▼
  完成
```

### 5.3 多 Agent 协作链路（code+academic）

```
前端 POST /api/router/chat/sse
  │  AgentRouter → tag = "code+academic"
  │
  ▼
AgentOrchestrator.collaborateAcademicThenCode()
  │
  ├─ Phase 1: AcademicResearcherAgent.runFlux()
  │     SSE 事件正常推送 (thinking/tool_call/tool_result/answer)
  │     过滤 done 事件，替换为 handoff 事件
  │     收集学术输出
  │
  ├─ handoff 事件推送 (前端渲染"接力"标识)
  │
  └─ Phase 2: CodeCraftsmanAgent.runFlux(学术输出 + 原始问题)
        SSE 事件继续推送
        answer + done 结束
```

---

## 附录 A：全量 Java 类索引（72 个）

### 入口
1. `RyAiAgentApplication` — @SpringBootApplication 启动类

### Agent 层 (11)
2. `BaseAgent` — 抽象基类，SSE 事件定义、Flux.create
3. `AgentState` — 枚举 {IDLE, RUNNING, FINISHED, ERROR}
4. `ReActAgent` — 抽象，think() + act() ReAct 循环
5. `ToolCallAgent` — 具体，ToolCallingManager 手动工具执行
6. `YuManusAgent` — 通用万能 Agent（Fallback + 地图 MCP）
7. `YuManus` — @Deprecated 旧版 YuManus（单例）
8. `AcademicResearcherAgent` — 学术研究员
9. `AcademicConfig` — 学术研究员配置（工具注册 + Agent 工厂）
10. `CodeCraftsmanAgent` — 代码工匠
11. `CodeCraftsmanConfig` — 代码工匠配置
12. `ToolResultFormatter` — 工具结果格式化 + 路径脱敏

### 路由 & 编排 (2)
13. `AgentRouter` — LLM 意图分类 → code/academic/love/code+academic/general
14. `AgentOrchestrator` — 串行协作（学术 → 代码 + handoff 事件）

### App (1)
15. `LoveApp` — 恋爱大师（ChatClient + Advisor 链 + RAG + Tools + MCP）

### Controller 层 (6)
16. `RouterAgentController` — 主 SSE 入口，意图路由分发
17. `AgentController` — 代码工匠/学术研究员直达 + 文件上传
18. `AiController` — 恋爱大师/YuManus 遗留入口
19. `AuthController` — JWT 登录/注册/用户管理
20. `SessionController` — 会话 CRUD（userId 隔离）
21. `FileUploadController` — PDF 上传（50MB 限制，路径校验）

### Config 层 (2)
22. `SecurityConfig` — JWT 无状态 + CORS + 开关式 Swagger
23. `WorkspaceConfig` — 多租户工作空间路径管理

### Security 层 (5)
24. `JwtAuthenticationFilter` — Header / ?token= JWT 提取
25. `JwtUtil` — HMAC-SHA 密钥，Token 生成/验证
26. `RateLimitFilter` — 每用户 60s 固定窗口速率限制
27. `SecurityErrorSanitizer` — 路径/系统属性正则脱敏
28. `JwtAuthenticationEntryPoint` — 401 JSON 响应

### Advisor 层 (4)
29. `AuthCheckAdvisor` — 登录检查（当前 always true）
30. `MyLoggerAdvisor` — AI 请求/响应日志
31. `ReReaddingAdvisor` — Re2：重复用户问题前缀
32. `SensitiveWordAdvisor` — 暴力/赌博/色情等敏感词拦截

### RAG 层 (10)
33. `AcademicKnowledgeBase` — 学术向量库 CRUD（search/ingest/delete/stats）
34. `AcademicVectorStoreConfig` — academicVectorStore Bean（@Lazy, @Qualifier）
35. `LoveAppVectorStoreConfig` — loveAppVectorStore Bean（@Primary, @Lazy, 启动加载文档）
36. `LoveAppRagCloudAdvisorConfig` — DashScope 云知识库 Advisor
37. `LoveAppRagCustomAdvisorFactory` — 本地向量库 RAG Advisor 工厂
38. `LoveAppContextualQueryAugmenterFactory` — 空上下文提示工厂
39. `LoveAppDocumentLoader` — classpath:document/*.md 加载
40. `MyKeywordEnricher` — LLM 关键词元数据增强
41. `MyTokenTextSplitter` — Token 切片（200 token, 100 overlap）
42. `QueryRewriter` — LLM 查询重写

### Tool 层 (4)
43. `CodeExecutionTool` — Docker 沙箱代码执行（8 语言 + 静态安检）
44. `FileReadTool` — 多用户隔离文件读取（敏感扩展名黑名单）
45. `FileWriteTool` — 多用户隔离文件写入（1MB 限制）
46. `WebSearchTool` — Stack Exchange API 搜索 + SearchAPI Fallback

### Tool/Research 层 (4)
47. `PaperSearchTool` — 多源论文检索（OpenAlex + arXiv + PubMed）
48. `PDFParseTool` — PDFBox PDF 结构化解析
49. `ReportGeneratorTool` — iText PDF 学术报告生成
50. `KnowledgeBaseSearchTool` — PGVector 学术向量检索（session 隔离）

### Tool/Security (1)
51. `SandboxSecurityPolicy` — 代码静态安检 + Docker 安全参数

### 遗留 Tools (7)
52. `FileOperationTool` — 旧版文件读写（硬编码路径）
53. `PDFGenerationTool` — 旧版 PDF 生成（iText 简单版）
54. `ResourceDownloadTool` — URL 资源下载
55. `TerminalOperationTool` — 终端命令执行（Windows cmd.exe，安全风险）
56. `TerminateTool` — Agent 终止信号
57. `ToolRegistration` — 遗留工具统一注册 Bean
58. `WebScrapingTool` — Jsoup 网页抓取

### Skill 层 (4)
59. `ClearSessionVectorDocsSkill` — 会话向量+PDF 清理（安全约束：只删指定 sessionId）
60. `PdfParseSkill` — PDF 文本提取（PDFBox + 清洗 + 50K 截断）
61. `PdfVectorStoreSkill` — PDF 文本切片向量化入库（幂等 delete-first）
62. `ReferenceFormatSkill` — arXiv ID → GB/T 7714 参考文献格式

### ChatMemory (2)
63. `FileBasedChatMemory` — Kryo 文件序列化（废弃）
64. `PostgresChatMemoryRepository` — session_message 表持久化（20 消息窗口，2s 去重）

### Service 层 (2)
65. `SessionService` — 会话/消息 CRUD + LLM 标题生成
66. `UserService` — 用户管理 + BCrypt + 自动建 admin

### Repository (1)
67. `AppUserRepository` — 用户数据 JdbcTemplate 访问

### Entity (2)
68. `AppUser` — UUID id, username, passwordHash, UserRole
69. `UserRole` — 枚举 {ADMIN, USER}

### DTO (6)
70. `AcademicRequest` — 学术研究员请求（message, chatId, pdfFilePath）
71. `AcademicResponse` — 学术 SSE 事件（type/content/step/timestamp/tool）
72. `ChatSseRequest` — 统一 SSE 请求（message, sessionId, attachments）
73. `CodeRequest` — 代码工匠请求（message, chatId）
74. `CodeResponse` — 代码 SSE 事件
75. `FileAttachmentDTO` — 文件附件（filePath, sourceName）

### Constant (1)
76. `FileConstant` — FILE_SAVE_DIR = user.dir + /tmp

### Schedule & Task (2)
77. `WorkspaceCleanupSchedule` — 每天 03:00 清理 .sandbox/reports 过期文件
78. `SessionResourceCleanTask` — 每天 02:00 清理过期会话向量+PDF

---

## 附录 B：SSE 事件类型规范

| type | 含义 | 是否落库 | 前端渲染 |
|---|---|---|---|
| `thinking` | Agent 思考中间过程 | 否 | 思考气泡 |
| `tool_call` | 工具调用声明 | 否 | 工具调用卡片 |
| `tool_result` | 工具执行结果 | 否 | 工具结果卡片 |
| `step` | 步骤进度 | 否 | 进度条 |
| `answer` | 最终回答 | **是** | 回复内容 |
| `done` | 任务完成 | 否 | 结束标识 |
| `error` | 错误信息 | 否 | 错误提示 |
| `handoff` | Agent 接力 | 否 | 接力标识（仅 code+academic） |

---

## 附录 C：环境变量清单

| 变量 | 默认值 | 说明 |
|---|---|---|
| `DASHSCOPE_API_KEY` | — | DashScope API 密钥（必填） |
| `AMAP_MAPS_API_KEY` | — | 高德地图 API 密钥 |
| `SPRING_DATASOURCE_URL` | — | RDS 连接串 |
| `SPRING_DATASOURCE_USERNAME` | — | RDS 用户名 |
| `SPRING_DATASOURCE_PASSWORD` | — | RDS 密码 |
| `ADMIN_USERNAME` | admin | 管理员账号 |
| `ADMIN_PASSWORD` | — | 管理员密码 |
| `JWT_SECRET` | — | JWT 签名密钥（≥32 字符） |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://localhost:3000` | CORS 白名单 |
| `RATE_LIMIT` | 30 | 每用户每分钟请求上限 |
| `SWAGGER_PUBLIC` | true | Knife4j 开关（生产设 false） |
| `MCP_ENABLED` | true | MCP 启用开关（容错） |
| `MCP_NPX_CMD` | npx.cmd (Win) / npx (Linux) | MCP npx 命令路径 |
| `MCP_REQUEST_TIMEOUT` | 60s | MCP 请求超时 |
| `SPRING_AI_DASHSCOPE_CHAT_OPTIONS_MODEL` | qwen-plus | 模型覆盖（环境变量优先 yml） |
