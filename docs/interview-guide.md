# AI Agent 项目面试宝典

> 基于 ry-ai-agent 项目（Spring Boot 3.4.4 + Spring AI 1.0.0 + DashScope + PGVector）

---

## 第一部分：项目概述（30 秒电梯演讲）

这是一个**多 Agent 协作的 AI 智能体系统**，基于 Spring Boot 3 + Spring AI 1.0 构建。核心设计是**意图路由 + 专家 Agent 分治 + 多 Agent 串行编排**，支持代码生成、学术研究、恋爱咨询、通用问答四大场景。技术亮点包括：SSE 实时事件流、RAG 向量检索、MCP 工具协议、JWT 认证 + Docker 代码沙箱、ReAct 推理循环手动控制。

---

## 第二部分：项目架构图

```
┌─────────────── 前端 (Vue3 + SSE) ───────────────┐
│  ChatView → EventSource → 解析 JSON 事件 → 渲染   │
└────────────────────┬────────────────────────────┘
                     │ SSE (text/event-stream)
┌────────────────────▼────────────────────────────┐
│           RouterAgentController                  │
│     AgentRouter → LLM 意图识别 → 路由分发         │
└──┬──────┬──────┬──────────┬─────────────────────┘
   │      │      │          │
   ▼      ▼      ▼          ▼
 代码   学术   恋爱    code+academic
 工匠   研究员  大师   → Orchestrator串行
   │      │      │          │
   │      │      │      学术→handoff→代码
   ▼      ▼      ▼          ▼
 Tool   Tool   RAG       YuManus
 Call   Call   Advisor   (通用兜底)
   │      │      │          │
   ▼      ▼      ▼          ▼
文件/   论文/   PGVector   高德MCP
代码/   PDF/   恋爱向量    地图工具
搜索    报告
```

---

## 第三部分：核心面试题

### 一、项目整体设计

#### Q1：为什么用多 Agent 架构而不是单 Agent？

**答**：
1. **职责隔离**：代码工匠和学术研究员的工具集完全不同（文件操作 vs 论文搜索），单 Agent 的 tool 列表太长会导致 LLM 工具选择准确率下降
2. **Prompt 专业化**：每个 Agent 有专属 system prompt，代码工匠侧重"先写后验证"，学术研究员强调"强制引用+多源校验+GB/T 7714"
3. **温度差异化**：代码工匠 temperature=0.3（确定性输出），学术研究员 0.5（需要一定创造力），路由 0.0（确定性分类）
4. **安全边界**：代码沙箱工具只给代码工匠，地图 MCP 只给 YuManus，不会出现恋爱大师执行代码的安全问题

#### Q2：意图路由是怎么实现的？为什么不直接让用户选？

**答**：
`AgentRouter` 把用户输入（截取前 200 字）+ 预定义的路由 prompt 发给 LLM（temperature=0.0），LLM 返回 `code/academic/love/code+academic/general` 标签。

不用用户选的原因：
1. **降低使用门槛**——用户不需要理解 Agent 概念
2. **支持复合意图**——"搜论文并实现算法"会路由到 `code+academic`，触发多 Agent 协作
3. **路由 LLM 成本极低**——temperature=0.0 确保确定性，单次调用 <0.01 元

#### Q3：多 Agent 协作（code+academic）是怎么串行的？

**答**：
`AgentOrchestrator.collaborateAcademicThenCode()`：
1. **阶段 1**：学术研究员完整执行，收集所有 SSE 事件
2. **过滤 done 事件**——防止前端提前关闭 EventSource
3. **插入 handoff 事件**——标记阶段切换，前端渲染"交接"UI
4. **阶段 2**：将学术研究员的最终 answer + 用户原始输入拼接，作为代码工匠的输入
5. 阶段 2 的 answer 事件会自动落库

关键：上游的**中间过程**（thinking/tool_call/tool_result）只推前端展示，**不传给下游**，只传最终 answer，避免上下文爆炸。

---

### 二、SSE 实时事件流

#### Q4：SSE 事件是怎么产生和推送的？

**答**：
1. Controller 返回 `Flux<ServerSentEvent<String>>`
2. Agent 的 `runFlux()` 用 `Flux.create(sink -> {...})` 创建流
3. **关键**：`Schedulers.boundedElastic().schedule()` 把 ReAct 循环调度到独立线程——因为 LLM 调用是阻塞的，如果在 subscriber 线程执行会阻塞事件推送
4. 每步 `emitSinkEvent(sink, type, content, step)` 推送 JSON 事件
5. 前端 `EventSource` 逐条接收并渲染

#### Q5：为什么不用 WebSocket 而用 SSE？

**答**：
1. **单向推送即可**——AI 对话是"用户发一条，AI 流式回一条"，不需要全双工
2. **自动重连**——浏览器 EventSource 天然支持断线重连
3. **HTTP 协议**——不需要额外的 WebSocket 升级，JWT 认证直接复用 `?token=` 参数
4. **兼容性好**——比 WebSocket 更容易穿透代理和防火墙

#### Q6：SSE 遇到的 Spring Security 问题怎么解决的？

**答**：
SSE 流结束后，Tomcat 做异步派发（asyncDispatch），此时 SecurityContext 已丢失（ThreadLocal 不跨线程），Spring Security 拒绝请求但响应已 committed，导致 `AuthorizationDeniedException` 无法正常处理。

修复：`SecurityConfig` 中加 `dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()`。ASYNC dispatch 是原始请求的延续，原始请求已经过认证，放行是安全的。

---

### 三、ReAct 推理循环

#### Q7：ReAct 模式是什么？你项目里怎么实现的？

**答**：
ReAct = **Re**asoning + **Act**ing，每一步先思考（think）再行动（act），循环直到任务完成。

实现：
- `ToolCallAgent.thinkForStream()`：拼接消息上下文 → 调用 LLM → 解析 toolCalls → 如果有工具调用返回 true
- `ToolCallAgent.actForStream()`：执行工具 → 将结果追加到消息上下文 → 检测 doTerminate
- 循环条件：`step < maxSteps && state == RUNNING && !cancelled`
- 终止条件：LLM 不再调用工具（自然结束）或 调用 TerminateTool（主动结束）

#### Q8：为什么禁用 Spring AI 的内置工具自动执行？

**答**：
`internalToolExecutionEnabled=false`，原因：
1. **事件推送**——手动控制才能在 think 和 act 之间插入 SSE 事件（tool_call → tool_result）
2. **安全审计**——手动执行可以记录工具调用详情、脱敏参数
3. **错误处理**——手动执行可以捕获工具异常并推送 error 事件，自动执行会静默失败
4. **终止控制**——手动执行可以检测 TerminateTool 调用并 setState(FINISHED)

---

### 四、RAG 向量检索

#### Q9：RAG 的完整流程是什么？

**答**：
学术场景：
1. `PaperSearchTool.searchPapers()` → OpenAlex/arXiv/PubMed 搜索论文
2. `AcademicKnowledgeBase.ingestPaper()` → 论文摘要 Embedding → 写入 PGVector（幂等：先删旧再插新）
3. `KnowledgeBaseSearchTool.searchKnowledgeBase()` → 用户查询 Embedding → PGVector 相似度搜索（COSINE + HNSW 索引）
4. 搜索结果注入 Agent 上下文 → LLM 生成最终回答

恋爱大师场景：
1. `LoveAppDocumentLoader.loadMarkdowns()` → 加载 3 篇知识文档
2. `MyTokenTextSplitter.splitCustomized(chunk=200, overlap=100)` → 分块
3. `MyKeywordEnricher.enrichDocuments()` → AI 补充关键词元数据
4. `loveAppVectorStore.add()` → Embedding 入库
5. `LoveAppRagCustomAdvisorFactory` → 创建 RAG Advisor → 按 status 过滤 + 相似度阈值检索

#### Q10：为什么用 PGVector 而不是独立的向量数据库（Milvus/Weaviate）？

**答**：
1. **架构简单**——一个 PostgreSQL 实例同时存业务数据（session/message）和向量数据，不需要维护额外服务
2. **事务一致性**——向量入库和业务操作在同一个 DB 事务内
3. **够用**——HNSW 索引 + COSINE 距离，百万级向量检索延迟 <50ms，满足当前规模
4. **运维成本低**——RDS PostgreSQL 开个 pgvector 扩展就行，不需要额外部署

不足：如果向量规模超千万级，PGVector 性能不如专用向量库，需要迁移。

#### Q11：向量表的 id 为什么必须用 UUID 而不是 BIGSERIAL？

**答**：
Spring AI 的 `PgVectorStore.add()` 内部生成 `UUID.randomUUID()` 作为 Document id，如果表定义 id 为 BIGSERIAL，插入时会类型不匹配报错。这是 Spring AI 1.0 的设计约束，不可更改。

---

### 五、MCP 工具协议

#### Q12：MCP 是什么？你项目怎么用的？

**答**：
MCP（Model Context Protocol）是 Anthropic 提出的**标准化的 AI 工具调用协议**，让 LLM 能调用外部工具。

项目用法：
1. `spring-ai-starter-mcp-client` 自动启动 MCP 客户端
2. Stdio 模式：`npx -y @amap/amap-maps-mcp-server@0.0.8` 启动高德地图 MCP Server
3. Spring AI 自动发现 MCP Server 暴露的工具（天气查询、地址解析、POI 搜索等）
4. `YuManusAgent` 加载 MCP 工具，其他 Agent 不加载（工具隔离）
5. 通过 `isAmapTool()` 过滤确保地图工具只在 YuManus 中可用

#### Q13：MCP 遇到的版本问题？

**答**：
`@amap/amap-maps-mcp-server` 的 npm 最新版本号有歧义。必须固定 `@0.0.8`——npm 上 1.0.x 版本实际不存在，`npx` 会拉包失败导致 MCP 进程启动不了，进而 Spring 容器因为 MCP 初始化失败而崩溃。

解决方案：
1. 固定版本 `@0.0.8`
2. `MCP_REQUEST_TIMEOUT=60s`（默认 20s 不够 npx 首次下载）
3. `MCP_ENABLED` 开关允许跳过 MCP 容错启动

---

### 六、安全设计

#### Q14：安全加固做了哪些？按优先级排列

**答**：

| 优先级 | 问题 | 方案 |
|--------|------|------|
| P0-1 | 代码沙箱 RCE | 禁用 ProcessBuilder 回退，Docker 不可用时直接拒绝；Docker 参数 `--cap-drop=ALL --network=none --read-only --pids-limit=64` |
| P0-2 | 零认证 | Spring Security + JWT；放行仅 `/auth/*` + Swagger；SSE 支持 `?token=` 参数 |
| P0-3 | CORS 过宽 | 收紧到配置白名单，`CORS_ALLOWED_ORIGINS` 环境变量，localhost 通配可关闭 |
| P1-4 | Swagger 生产暴露 | `knife4j.enable` → `${SWAGGER_PUBLIC:true}`，生产设 false |
| P1-5 | 路径泄露 | `SecurityErrorSanitizer` 正则替换 Windows/Unix 绝对路径为 `[PATH]` |
| P1-6 | 无速率限制 | `RateLimitFilter` 令牌桶算法，30 次/分钟/用户 |
| P2-7 | JWT 短密钥 | 密钥 <32 字节直接 throw，拒绝启动（不再 zero-padding） |
| P2-8 | 硬编码密钥 | 删除 demo 包（含明文 API Key）；application-local.yml 由 .gitignore 保护 |

#### Q15：代码沙箱的安全策略是什么？

**答**：
双重防护：
1. **静态分析**（`SandboxSecurityPolicy`）：执行前正则扫描代码，黑名单包括 `rm -rf`、`os.system`、`subprocess.Popen`、`Runtime.getRuntime().exec()` 等；Python/Node 禁止导入 os.subprocess 等危险模块
2. **Docker 隔离**：`--cap-drop=ALL`（移除所有 Linux capabilities）、`--network=none`（无网络）、`--read-only`（只读文件系统）、`--pids-limit=64`（限制进程数）、`--memory=256m`、30s 超时
3. **降级模式**（Docker 不可用时）：只允许 Python/JS/Java/SQL 四种语言，禁止 ProcessBuilder 回退到宿主机执行

#### Q16：用户数据隔离怎么做？

**答**：
1. **认证层**：JWT 解析 userId → 所有 API 按 userId 过滤
2. **会话层**：`SessionController.isSessionOwnedByUser()` 校验会话归属
3. **文件层**：`WorkspaceConfig.getWorkspacePath(userId, agentType)` → `{basePath}/{userId}/{agentType}`；`sanitizeUserId()` 防路径穿越（禁止 `../`）；`validatePathBelongsToUser()` 防跨用户
4. **向量层**：学术知识库 `search()` 支持 `sessionId` 过滤

---

### 七、数据持久化与记忆

#### Q17：对话记忆怎么实现？

**答**：
`PostgresChatMemoryRepository` 基于 `session_message` 表 + JdbcTemplate：
1. **存储**：用户消息即时落库；AI 回复在 SSE 流结束后 doOnComplete 中落库（只存 `answer` 类型）
2. **加载**：Agent 创建时 `loadHistoryMessages()` 从 DB 读取历史消息（只加载 `user_message` + `answer` 类型），注入 Agent 的 messageList
3. **隔离**：按 sessionId 分组，每个会话独立记忆
4. **清理**：软删除（is_deleted=true），定时清理过期文件

为什么不用 InMemoryChatMemoryRepository？——多实例/重启后记忆丢失，生产不可接受。

#### Q18：消息存储为什么区分 event_type？

**答**：
`session_message` 表的 `event_type` 字段区分：
- `user_message`：用户输入 → 必须加载到记忆
- `answer`：AI 最终回复 → 必须加载到记忆
- `thinking/tool_call/tool_result`：中间过程 → **不加载到记忆**

原因：
1. 中间过程太长，加载到记忆会占满上下文窗口
2. 中间过程对下一轮对话没有语义价值
3. 只加载 user+answer 对，确保记忆是"用户问-AI答"的对话对

---

### 八、Spring AI 框架

#### Q19：Spring AI 1.0 的核心组件？

**答**：
- `ChatClient`：统一 LLM 调用入口（同步/流式）
- `ChatModel`：底层模型实现（DashScopeChatModel）
- `ToolCallback`：工具定义（@Tool 注解自动生成）
- `ToolCallingManager`：工具执行管理
- `VectorStore`：向量存储抽象（PgVectorStore）
- `Advisor`：拦截器模式（RAG Advisor、ChatMemoryAdvisor）
- `DocumentReader/Transformer/Writer`：ETL 管道

#### Q20：ChatClient 和 ChatModel 的区别？

**答**：
- `ChatModel`：底层接口，直接调用 LLM API，需要手动拼接 Prompt
- `ChatClient`：高层 API，Builder 模式，支持 `.advisors()`/.tools()/.system()` 链式调用，自动管理上下文

类比：ChatModel 是 JDBC，ChatClient 是 JdbcTemplate。

---

### 九、项目亮点与难点

#### 亮点 1：SSE 实时事件流 + ReAct 手动控制

**难点**：Spring AI 默认的工具执行是自动的，无法在中间插入 SSE 事件。需要禁用自动执行，手动管理消息上下文，在 think 和 act 之间精准推送事件。

**解决方案**：
1. `internalToolExecutionEnabled=false` 禁用自动执行
2. `ToolCallAgent` 手动维护 `messageList`（UserMessage + AssistantMessage + ToolResponseMessage）
3. `Schedulers.boundedElastic()` 调度阻塞 LLM 调用到独立线程
4. 7 种事件类型（thinking/tool_call/tool_result/step/answer/done/error）覆盖完整生命周期

**面试价值**：展示了对 Spring AI 底层机制的理解，以及"框架不满足需求时如何绕过限制"的能力。

#### 亮点 2：多 Agent 串行编排 + Handoff

**难点**：两个 Agent 串行执行，第一个 Agent 的 SSE 流还没结束，前端怎么知道切换到第二个 Agent？

**解决方案**：
1. `AgentOrchestrator` 收集学术研究员的完整事件流
2. 过滤 `done` 事件（防止前端提前关闭 EventSource）
3. 插入 `handoff` 事件（`agent_source` 字段标记来源）
4. 前端根据 `agent_source` 渲染不同 Agent 图标和颜色

**面试价值**：多 Agent 协作是 AI Agent 领域的热门方向，handoff 是 OpenAI Swarm 论文的核心概念。

#### 亮点 3：RAG 知识库闭环

**难点**：论文搜索结果需要自动入库，但同一篇论文不能重复 Embedding（费钱 + 检索去重）。

**解决方案**：
1. `AcademicKnowledgeBase.ingestPaper()` 幂等设计：先 `DELETE FROM academic_vectors WHERE metadata->>'paperId' = ?` 再插入
2. `PaperSearchTool` 搜索后自动调用 `ingestAbstract()` 缓存
3. 后续同类查询直接走 `KnowledgeBaseSearchTool` 本地检索，减少 API 调用

**面试价值**：RAG 不是简单的"向量搜索"，数据生命周期管理（入库、去重、清理）才是工程难点。

#### 亮点 4：代码沙箱双重防护

**难点**：用户提交的代码可能有恶意操作，需要在不影响功能的前提下确保安全。

**解决方案**：
1. 静态分析（SandboxSecurityPolicy）拦截高危模式
2. Docker 容器隔离（最小权限原则）
3. 降级模式（Docker 不可用时限制语言 + 禁用宿主机执行）

**面试价值**：AI Agent 的安全性是生产部署的硬性要求，展示了对 RCE 风险的深刻理解。

#### 亮点 5：环境变量驱动的多环境适配

**难点**：本地 Windows + 云 Linux，配置不同（npx.cmd vs npx），安全级别不同（Swagger 开/关）。

**解决方案**：
1. `application.yml` 所有安全相关配置用 `${ENV:default}` 占位符
2. Knife4j → `${SWAGGER_PUBLIC:true}`，MCP 命令 → `${MCP_NPX_CMD:npx.cmd}`
3. `application-local.yml` gitignored，云服务器 git clone 后不存在
4. 云端只设环境变量，零代码修改

**面试价值**：这是 12-Factor App 的核心原则——配置与代码分离。

---

### 十、数据流转全景图

#### 用户发起对话的完整数据流

```
1. 前端 EventSource GET /api/router/chat/sse?message=xxx&sessionId=xxx&token=xxx
   │
2. JwtAuthenticationFilter: 解析 token → 设置 SecurityContext(userId, role)
   │
3. RateLimitFilter: 令牌桶检查 → 30次/分钟
   │
4. RouterAgentController:
   │  a. 推送 meta 事件 {source, label}
   │  b. AgentRouter.route(message) → LLM → "code"
   │  c. 用户消息落库 session_message (role=user, event_type=user_message)
   │  d. loadHistoryMessages(sessionId) → 注入 Agent 上下文
   │
5. CodeCraftsmanAgent.runFlux(message):
   │  Flux.create(sink → Schedulers.boundedElastic().schedule(() → {
   │    for step 1..10:
   │      thinkForStream(sink, step):
   │        → 拼接 nextStepPrompt
   │        → ChatClient.prompt().call()  [DashScope qwen-plus]
   │        → 推送 thinking 事件
   │        → 解析 toolCalls → 推送 tool_call 事件
   │      actForStream(sink, step):
   │        → ToolCallingManager.executeToolCalls()
   │        → 推送 tool_result 事件
   │        → 检测 TerminateTool → setState(FINISHED)
   │  }))
   │
6. 流结束 → doOnComplete:
   │  解析 answer 事件内容 → 落库 session_message (role=assistant, event_type=answer)
   │  推送 done 事件
   │
7. 前端:
   解析 JSON 事件 → thinking 显示"思考中" → tool_call 显示工具卡片 → answer 显示最终回答 → done 关闭连接
```

#### RAG 学术检索数据流

```
1. AcademicResearcherAgent.thinkForStream() → LLM 决定调用 searchPapers
2. PaperSearchTool.searchPapers("transformer attention"):
   │  a. 并行搜索 OpenAlex + arXiv + PubMed
   │  b. OpenAlex: GET /works?search=transformer+attention&sort=cited_by_count:desc
   │  c. arXiv: GET /api/query?search_query=ti:transformer+attention
   │  d. 合并去重 → 返回论文列表
3. AcademicKnowledgeBase.ingestAbstract():
   │  a. DELETE FROM academic_vectors WHERE metadata->>'paperId' = ?  [幂等]
   │  b. DashScope text-embedding-v2 → 1536 维向量
   │  c. INSERT INTO academic_vectors (content, metadata, embedding)
4. 后续查询 → KnowledgeBaseSearchTool.searchKnowledgeBase():
   │  a. 用户查询 → DashScope Embedding
   │  b. PGVector similarity_search (COSINE + HNSW) → top-5
   │  c. 返回结果注入 Agent 上下文
```

---

### 十一、Agent 八股文

#### A1：什么是 AI Agent？和普通 LLM 调用有什么区别？

| 维度 | LLM 调用 | AI Agent |
|------|---------|----------|
| 执行方式 | 单次输入→输出 | 循环思考→行动→观察 |
| 工具使用 | 无 | 可调用外部工具（API/文件/代码执行） |
| 记忆 | 无（或有限上下文窗口） | 有（对话历史 + 长期记忆） |
| 自主性 | 被动回答 | 主动规划、拆解任务、自我纠正 |
| 终止 | 一次输出即结束 | 自主判断任务完成（TerminateTool） |

#### A2：Agent 的核心设计模式有哪些？

1. **ReAct**（Reasoning + Acting）：每步先思考再行动，本项目采用
2. **Plan-and-Execute**：先制定完整计划，再逐步执行
3. **Reflection**：执行后自我评估，不满足则重试
4. **Multi-Agent**：多个 Agent 协作（本项目：路由 + 专家 + 编排器）
5. **Tool Use**：LLM 作为工具调度器，根据输入选择合适工具

#### A3：Function Calling / Tool Calling 的原理？

1. 开发者定义工具（名称、描述、参数 JSON Schema）
2. 用户输入 + 工具定义一起发给 LLM
3. LLM 判断是否需要调用工具 → 返回结构化的工具调用请求（tool_name + args）
4. 框架执行工具 → 将结果返回给 LLM
5. LLM 基于工具结果生成最终回答

本项目关键：禁用了步骤 4 的自动执行，手动控制以插入 SSE 事件。

#### A4：MCP 和 Function Calling 的区别？

| 维度 | Function Calling | MCP |
|------|-----------------|-----|
| 定义方 | LLM 提供商（OpenAI/Google） | Anthropic 提出的开放协议 |
| 工具来源 | 硬编码在代码中 | 动态发现（Server 暴露，Client 发现） |
| 传输方式 | API 调用内嵌 | Stdio/SSE 独立进程通信 |
| 工具生态 | 有限 | 任何实现 MCP 协议的 Server |
| 适合场景 | 少量固定工具 | 需要动态扩展工具集 |

本项目：内置工具用 Function Calling（FileReadTool 等），外部服务用 MCP（高德地图）。

#### A5：RAG 的优化策略有哪些？

1. **检索优化**：混合检索（向量 + 关键词）、查询重写（Query Rewriter）、多路召回
2. **分块优化**：语义分块（替代固定长度）、父子文档（小块检索+大块返回）、元数据增强（关键词/摘要）
3. **生成优化**：上下文压缩、引用溯源、无结果降级（"我只能回答恋爱相关问题"）
4. **工程优化**：向量去重（幂等入库）、会话隔离（sessionId 过滤）、增量更新

本项目实践了：查询重写（`QueryRewriter`）、元数据增强（`KeywordEnricher`）、向量去重（`DELETE + INSERT`）、会话隔离、无结果降级。

#### A6：Agent 记忆的几种实现方式？

1. **窗口记忆**：保留最近 N 条消息（本项目恋爱大师 max_messages=20）
2. **摘要记忆**：老消息用 LLM 压缩为摘要
3. **向量记忆**：历史对话 Embedding 存入向量库，检索相关记忆
4. **数据库持久化**：存入关系数据库，按 sessionId 加载（本项目主方案）

本项目：`PostgresChatMemoryRepository` 基于 session_message 表，加载 user_message + answer 对。

#### A7：SSE vs WebSocket vs Long Polling？

| 维度 | SSE | WebSocket | Long Polling |
|------|-----|-----------|-------------|
| 方向 | 单向（服务器→客户端） | 双向 | 单向（模拟） |
| 协议 | HTTP | WS 升级 | HTTP |
| 重连 | 浏览器自动 | 需手动 | 需手动 |
| 适用场景 | AI 流式输出 | 聊天室/协同编辑 | 兼容旧浏览器 |

本项目选 SSE：AI 对话是典型的单向流式场景。

#### A8：Prompt Engineering 在 Agent 中的关键实践？

1. **角色设定**：CodeCraftsman 是"全栈代码工匠"，AcademicResearcher 强调"证据等级+强制引用"
2. **工具描述**：精准的工具名 + 参数说明，减少 LLM 选择错误
3. **自检规则**："不要宣布而不执行"——禁止 Agent 说"我将使用XX工具"却不调用
4. **输出格式约束**：双语输出硬约束、GB/T 7714 参考文献格式
5. **终止条件**：TerminateTool 描述为"任务完成后调用"，引导 Agent 主动结束

---

### 十二、面试高频追问

#### 追问 1：如果用户量增长 10 倍，你的系统有哪些瓶颈？

| 瓶颈 | 位置 | 解决方案 |
|------|------|---------|
| LLM 并发 | DashScope API 限流 | 队列 + 令牌桶 + 降级（排队提示） |
| SSE 连接数 | Tomcat 线程池 | 迁移到 WebFlux + Netty（或用 Nginx SSE 代理） |
| 向量检索 | PGVector HNSW | 迁移到 Milvus/Qdrant，支持分片和分布式 |
| 数据库连接 | HikariCP 10 连接 | 调大连接池 + 读写分离 |
| Docker 沙箱 | 单机 Docker | Docker pool + Kubernetes 调度 |

#### 追问 2：如何保证 LLM 输出的质量？

1. **Temperature 控制**：代码类低温度（0.3），创意类高温度（0.5）
2. **Max Steps 限制**：防止无限循环（代码 10 步，学术 15 步）
3. **强制引用**：学术研究员 prompt 要求每个论点必须有引用
4. **工具校验**：代码执行后验证输出，学术搜索后校验论文是否存在
5. **自检规则**："不要宣布而不执行"

#### 追问 3：如果 LLM 幻觉导致工具调用错误参数怎么办？

1. **工具层校验**：每个 Tool 方法内部验证参数（FileReadTool 校验路径存在、CodeExecutionTool 校验语言支持）
2. **异常捕获**：`actForStream` 中 catch 工具异常，推送 error 事件
3. **ReAct 自纠正**：工具报错后，LLM 看到错误结果，可以在下一步换一种方式重试
4. **SandboxSecurityPolicy**：代码执行前静态分析，拦截高危操作

---

### 十三、版本演进与设计决策

| 版本 | 核心改动 | 设计决策 |
|------|---------|---------|
| v1 | 会话持久化 | 先修基本功能，再谈高级特性 |
| v2 | 对话记忆持久化 | InMemory→PostgreSQL，重启不丢数据 |
| v3 | 多 Agent 协作 | 路由+编排器+handoff，处理复合意图 |
| v4 | 高德 MCP 替换 Brave | 通用搜索→垂直地理工具，MCP 协议标准化 |
| v5 | 学术搜索 + Prompt 修复 | Semantic Scholar→OpenAlex（免费无 Key），arXiv HTTPS 跳转 |
| v7 | 多人环境安全加固 | userId 隔离 + WorkspaceConfig + 文件工具沙箱化 |
| v9 | 上线部署安全加固 | JWT/速率限制/路径脱敏/密钥清理/环境变量化 |

每个版本的设计决策都有"为什么这样选"的 reasoning，面试时能说清楚比功能本身更有价值。
