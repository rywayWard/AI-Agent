# 个人简历

## 基本信息

- **姓名**：[待填写]
- **求职意向**：Java 后端开发工程师 / AI 应用开发工程师
- **技术栈**：Java 17+ / Spring Boot 3.x / Spring AI 1.0 / Reactor / PostgreSQL / Docker / Vue.js

---

## 项目经历

### 多智能体 AI 协作系统（ry-ai-agent）

**项目周期**：2026.06 — 至今 ｜ **角色**：独立开发 ｜ **线上地址**：http://140.143.125.84

**项目简介**：基于 Spring Boot 3.4 + Spring AI 1.0 构建的多智能体协作平台，集成 4 个垂直 Agent（学术研究员、代码工匠、恋爱大师、通用助手），支持智能意图路由、多 Agent 串行协作、RAG 知识库检索、MCP 工具调用，全容器化部署于腾讯云轻量服务器。

---

#### 核心架构设计

**1. ReAct 循环 + 提示词驱动的自主决策 Agent 框架**

设计了 `BaseAgent → ReActAgent → ToolCallAgent → 具体Agent` 四层继承体系，Agent 通过 `nextStepPrompt` 引导 LLM 在每一步自主决定调用哪个工具或结束任务，而非硬编码状态机。学术研究员 Agent 可在 1~15 步内灵活完成从论文检索到报告生成的全流程，代码工匠 Agent 通过 CRITICAL RULES 提示词强制 LLM 每步必须执行工具调用，杜绝"只描述不执行"问题。

**2. 多智能体协作编排**

实现 `AgentOrchestrator` 串行编排：学术研究员完整输出后，将研究结果 + 用户原始问题合并传给代码工匠，两阶段通过 SSE `handoff` 事件衔接。关键设计：过滤学术阶段 `done` 事件避免前端过早关闭 EventSource，`Flux.concat()` 实现阶段拼接，每条事件注入 `agent_source` 字段标识来源 Agent。

**3. LLM 意图路由分发**

`AgentRouter` 通过 60 行精炼 system prompt 定义 5 类意图规则（code / academic / love / code+academic / general），单次 LLM 调用完成分类，academic 优先于 code 防误判，异常兜底 general 确保可用性。

---

#### 实时流式输出

**4. 基于 Reactor Flux 的 SSE 事件流架构**

采用 `Flux.create + FluxSink + Schedulers.boundedElastic()` 方案，将阻塞的 ReAct 循环调度到独立线程，实现 7 种 SSE 事件的逐步实时推送（thinking → tool_call → tool_result → step → answer → done → error）。`doOnCancel()` + `volatile cancelled` 实现前端中断机制。`ToolResultFormatter` 统一将工具原始 JSON 转为中文摘要 + 路径脱敏，`content`（可读摘要）与 `detail`（原始数据）双层展示。

---

#### RAG 知识库体系

**5. 双向量库隔离 + 会话级 RAG**

设计两套 PGVector 向量库：`love_app_vectors`（全局共享，启动时从 classpath Markdown 加载，KeywordEnricher 增强检索）和 `academic_vectors`（按 sessionId 隔离，FilterExpressionBuilder 实现 `metadata->>'sessionId'` 过滤）。PDF 文档经 PDFBox 解析 → 5 步文本清洗 → TokenTextSplitter(800,120) 切片 → DashScope embedding 1536d → 幂等 delete-first 入库，实现上传→解析→入库→检索→回答全链路。

**6. 多源学术搜索 + 自动缓存**

`PaperSearchTool` 集成 OpenAlex（免费，引用排序，polite pool 10RPS）、arXiv（Atom XML 解析，HTTPS + 301 重定向处理）、PubMed 三源，按标题相似度去重（OpenAlex 优先），搜索结果自动缓存 abstract 到 PGVector。`ReferenceFormatSkill` 调 arXiv API 生成 GB/T 7714 标准参考文献格式。

---

#### 安全与多租户

**7. 多租户工作空间隔离 + 三层文件安全防线**

`WorkspaceConfig` 管理路径模板 `{basePath}/{userId}/{agentType}/...`，三层防线：文件名正则+黑名单、路径规范化检测 `..` 穿越、`validatePathBelongsToUser()` 跨用户越权校验。上传返回相对路径不泄露服务器目录，定时任务自动清理 7 天过期文件。

**8. JWT 认证 + 速率限制 + 错误脱敏**

Spring Security 无状态 JWT（Bearer Header + `?token=` 兼容 SSE EventSource），`RateLimitFilter` 每用户滑动窗口限流（可配置 QPS），`SecurityErrorSanitizer` 正则脱敏响应中的服务器路径和系统属性，`JwtUtil` 拒绝短密钥启动。

**9. Docker 沙箱代码执行**

`CodeExecutionTool` 仅 Docker 模式执行（`--cap-drop=ALL --read-only --network=none`），`SandboxSecurityPolicy` 静态分析代码危险操作（文件读写/网络/进程），ProcessBuilder 回退已禁用防止宿主机 RCE。

---

#### 外部集成与部署

**10. MCP stdio 集成高德地图**

Spring AI MCP Client 启动 `@amap/amap-maps-mcp-server` 子进程，stdin/stdout JSON-RPC 2.0 通信，高德 API Key 通过环境变量注入子进程。`ObjectProvider` 容错注入，MCP 不可用时不影响启动。`isAmapTool()` 名前缀筛选，仅 YuManusAgent 加载地图工具，严格工具隔离。

**11. 全容器化部署 + 环境变量密钥管理**

Docker Compose 全容器化（JAR + 前端 Nginx + MCP），宿主机零运行时依赖。所有密钥（DashScope/高德/JWT/数据库）通过 `${ENV_VAR:默认值}` 外部化注入，零代码修改即可切换环境。Flyway V1-V5 管理数据库 Schema 演进。

---

## 技术能力总结

| 领域 | 具体能力 |
|------|---------|
| **Spring 生态** | Spring Boot 3.4、Spring AI 1.0（ChatClient / ToolCallbacks / MCP Client / Advisors）、Spring Security（JWT）、Spring WebFlux（Flux/SSE） |
| **AI/LLM 应用** | ReAct Agent 框架、Prompt Engineering（system prompt / nextStepPrompt / BILINGUAL_ENFORCEMENT）、RAG（向量检索 + 查询重写 + 关键词增强）、Tool Calling（手动工具执行 + 工具选择引导） |
| **数据库** | PostgreSQL + pgvector（HNSW 索引、余弦检索、元数据过滤）、HikariCP 连接池、Flyway 迁移、JdbcTemplate |
| **安全** | JWT 无状态认证、速率限制、路径穿越/越权防护、Docker 沙箱隔离、响应脱敏、CORS 白名单 |
| **前端** | Vue 3 + Vite、EventSource SSE 实时渲染、Markdown 代码高亮、多 Agent 图标区分 |
| **DevOps** | Docker 全容器化、docker-compose 编排、Nginx 反代、UFW 防火墙、阿里云 RDS 对接 |
| **设计模式** | Per-Request Agent 实例隔离、ObjectProvider 延迟注入容错、策略路由、双向量库分治、Reactor 背压流式输出 |

---

## 教育背景

- [待填写]

---

## 自我评价

具备从 0 到 1 独立构建 AI 应用的全栈能力：从 Agent 框架设计、Prompt Engineering、RAG 知识库搭建，到安全加固、容器化部署，每个环节均有深度实践。注重架构决策的可解释性——每个设计都有明确的 Why 和已识别的 Trade-off，而非"别人这么做我也这么做"。对 AI 应用的工程化落地有系统性认知：SSE 实时流式、多租户安全隔离、密钥管理、工具调用引导、错误恢复策略等。
