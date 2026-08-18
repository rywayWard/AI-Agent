# HANDOFF.md — 项目交接文档

> 最后更新：2026-08-18 | 当前版本：v3（未提交的 YuManusAgent + Brave Search 改动在 v3 之后）

---

## 一、我们在做什么

**ry-ai-agent** 是一个多智能体 AI 系统，用户通过前端聊天界面提问，系统自动路由到不同 Agent（代码工匠、学术研究员、恋爱大师、通用助手），支持 SSE 流式输出、工具调用、RAG 知识库检索、多 Agent 串行协作。

**核心流程**：用户提问 → AgentRouter（LLM 分类）→ 对应 Agent 执行 ReAct 循环 → SSE 事件流推送到前端 → 最终 answer 落库

---

## 二、技术栈

| 层 | 技术 |
|---|---|
| **后端框架** | Spring Boot 3.4.4 + Spring AI 1.0.0 + Spring AI Alibaba (DashScope) 1.0.0.2 |
| **LLM** | 阿里云 DashScope qwen-plus（聊天 + 路由） |
| **Embedding** | DashScope text-embedding-v2（1536维，**不能用 v3**） |
| **数据库** | 阿里云 RDS PostgreSQL + pgvector 扩展 |
| **前端** | Vue 3 + Vite + EventSource（SSE） |
| **向量存储** | Spring AI PgVectorStore（两个表：`love_app_vectors` + `academic_vectors`） |
| **MCP** | Spring AI MCP Client Stdio 模式（本地 npx 子进程） |
| **API 文档** | Knife4j + SpringDoc |
| **数据库迁移** | Flyway |
| **运行端口** | 后端 8123（context-path: /api），前端 5173 |

---

## 三、已完成的功能

### 3.1 四个智能体

| Agent | 类 | 接口 | 前端入口 | 功能 |
|---|---|---|---|---|
| 代码工匠 | `CodeCraftsmanAgent` | `POST /api/agent/code/chat` | 侧边栏「代码工匠」 | 代码编写/执行/文件操作，工具：FileRead/Write/CodeExecution/WebSearch |
| 学术研究员 | `AcademicResearcherAgent` | `POST /api/agent/academic/chat` | 侧边栏「学术研究员」 | 论文搜索/知识库检索/PDF解析/报告生成，工具：Arxiv/PubMed/SemanticScholar/VectorSearch |
| 恋爱大师 | `LoveApp` | `POST /api/ai/love/chat` | 侧边栏「恋爱大师」 | RAG 增强对话，纯文本流式（非 JSON 事件），PostgresChatMemoryRepository |
| 通用助手 | `YuManusAgent` | `POST /api/ai/manus/chat` + 路由兜底 | 侧边栏「智能问答」 | 通用问答 + Brave Search 网页搜索，per-request 创建 |

### 3.2 智能路由

- `AgentRouter`：用 LLM 对用户问题分类，输出标签：`code` / `academic` / `love` / `code+academic` / `general`
- `RouterAgentController`：`POST /api/agent/router/chat`，根据标签分发到对应 Agent
- `code+academic` 组合标签 → `AgentOrchestrator.collaborate()` 串行执行（学术研究员 → 代码工匠）

### 3.3 多 Agent 协作

- `AgentOrchestrator`：串行编排学术研究员 → 代码工匠
- 学术研究员完整执行后，输出 JSON 技术方案，传给代码工匠
- 阶段间插入 `handoff` 事件，前端据此展示 Agent 切换
- 每个 SSE 事件携带 `agent_source` 字段标识来源 Agent

### 3.4 会话与记忆持久化

- `agent_session` 表：会话元数据
- `session_message` 表：聊天记录（仅 `answer` 类型落库，中间过程不存）
- `PostgresChatMemoryRepository`：恋爱大师对话记忆，基于 `session_message` 表
- `AgentController` / `RouterAgentController`：创建 Agent 后加载历史消息注入 `messageList`

### 3.5 Brave Search MCP 集成

- `mcp-servers.json`：配置 brave-search MCP server（Stdio 模式）
- `BraveSearchRateLimitInterceptor`：两层限流（单会话 5 次/全局 20 次每分钟）
- **仅 YuManusAgent 加载** brave-search 工具，其他 Agent 严格隔离
- `YuManusAgent`：在 `actForStream()` 前检查限流，超限则跳过工具调用，提示 LLM 用已有知识回答

### 3.6 SSE 事件流

- 事件类型：`thinking` / `tool_call` / `tool_result` / `step` / `answer` / `done` / `error` / `handoff`
- 前端 `isJson=true` 解析 JSON 事件，`isJson=false`（恋爱大师）纯文本流式
- 中间过程（thinking/tool_call/tool_result）只前端展示，不写入 session_message 表

### 3.7 Git 版本基线

| 版本 | Tag | Commit | 核心改动 |
|---|---|---|---|
| v1 | `v1` | `19473f9` | 会话持久化修复（autoUpdateTitle 删除、handleNewChat 创建 DB session） |
| v2 | `v2` | `5e9df4a` | 对话记忆持久化（PostgresChatMemoryRepository + AgentController 历史加载） |
| v3 | `v3` | `9c7ad6b` | 多 Agent 协作（AgentOrchestrator + handoff + agent_source） |
| **v3 之后** | 未 tag | — | YuManusAgent 重构 + Brave Search MCP + BraveSearchRateLimitInterceptor |

**回退命令**：`git checkout vN -- .`（N=1/2/3）

---

## 四、当前卡在哪 / 未完成事项

### 4.1 未提交的改动（v3 之后）

以下文件已修改但**未提交、未打 tag**：

```
M  src/main/java/.../agent/ToolCallAgent.java          (toolCallChatResponse: private → protected)
M  src/main/java/.../agent/YuManus.java                (@Component 已移除，@Deprecated)
M  src/main/java/.../agent/router/AgentOrchestrator.java (routeToGeneral + buildYuManusTools)
M  src/main/java/.../controller/AiController.java      (/ai/manus/chat 使用 YuManusAgent)
M  src/main/java/.../controller/RouterAgentController.java
M  src/main/resources/application.yml                  (brave-search + yu-manus 配置)
M  src/main/resources/mcp-servers.json                 (brave-search MCP server)
M  ry-ai-agent-frontend/src/components/Sidebar.vue     (移除超级智能体)

A  src/main/java/.../agent/YuManusAgent.java           (NEW: per-request 通用 Agent)
A  src/main/java/.../agent/router/BraveSearchRateLimitInterceptor.java (NEW: 限流拦截器)
```

**下一步**：这些改动需要测试验证后提交，建议打 tag `v4`。

### 4.2 已知未解决 Bug

- **Spring AI 1.0.0 + DashScope `responseData()` 双重转义问题**：SSE 事件中 JSON 内容可能被二次转义，导致前端解析异常。这是一个 Spring AI 框架层的问题，暂未修复。

### 4.3 部署阻塞项

- **RDS 隔离**：本地和云服务器共用同一 RDS，无用户隔离。部署线上必须换全新 RDS 实例。
- **用户数据隔离**：`agent_session` 表无 `user_id` 字段，上线前必须解决。
- **文件路径硬编码**：严禁写死 Windows `D:\` 路径，工作目录必须通过 yml 配置。

### 4.4 TODO 功能

- **CodeExecutionTool Docker 沙箱 → 云服务器 Docker**：当前 `docker.enabled=false`，本地降级模式只支持 Python/JS/Java/SQL。计划迁移到云服务器 Docker。
  - 方案 A（首选）：`DOCKER_HOST=tcp://云服务器IP:2375` 远程直连，代码零修改
  - 方案 B（备选）：改代码用 Docker REST API，更安全
  - 云服务器需构建 `code-craftsman-sandbox:latest` 镜像
- **Brave Search 生产部署**：当前 Stdio 模式（npx 子进程），生产环境建议切换 SSE/Streamable-HTTP 模式，规避 Linux 僵尸进程问题
- **Brave Search 免费额度**：2000次/月，必须依靠限流组件保护，避免超额产生账单

---

## 五、踩过的坑（绝对不要再踩）

### 5.1 数据库相关

| 坑 | 说明 |
|---|---|
| **PgVectorStore id 类型必须用 UUID** | Spring AI 生成 UUID id，如果用 BIGSERIAL 会导致类型不匹配报错。建表时 id 列必须用 `UUID DEFAULT gen_random_uuid()` |
| **Embedding 维度必须用 text-embedding-v2** | `text-embedding-v2` = 1536 维，`text-embedding-v3` = 最高 1024 维。当前所有表都是 1536 维，换 v3 会维度不匹配 |
| **`@Primary` vs `@Qualifier`** | `loveAppVectorStore` 标 `@Primary`，`academicVectorStore` 用 `@Qualifier("academicVectorStore")`。注入时必须用 `@Qualifier`，否则会注入错误的 VectorStore |
| **`@Lazy` 不能省** | 所有 DB 依赖的 Bean 必须 `@Lazy`，否则 RDS 连不上时整个应用启动失败 |
| **`ObjectProvider<ToolCallback[]>`** | 不能用 `@Resource`/`@Autowired` 直接注入数组（CGLIB 无法代理数组），必须用 `ObjectProvider` |
| **YAML 密码中的 `+` 号** | `Ry123+++` 中的 `+` 在 YAML 中必须用双引号包裹，否则解析出错 |

### 5.2 Spring AI 相关

| 坑 | 说明 |
|---|---|
| **`toolCallChatResponse` 访问权限** | 原来是 `private`，子类 `YuManusAgent` 需要访问判断是否为 Brave Search 工具调用，必须改为 `protected`。改回 `private` 会编译报错 |
| **`responseData()` 双重转义** | Spring AI 1.0.0 + DashScope 的已知问题，SSE 事件中 JSON 可能被二次转义。暂无修复，前端需做容错处理 |
| **MCP Stdio 模式** | 本地开发用 `npx.cmd`（Windows），Linux 服务器用 `npx`。生产环境建议切换 SSE 模式，避免僵尸进程 |

### 5.3 前端相关

| 坑 | 说明 |
|---|---|
| **`autoUpdateTitle()` 必须删除** | 这个方法会抢先给会话设标题"新对话"，导致 LLM 生成的标题无法覆盖。v1 已删除，不能再加回来 |
| **`handleNewChat()` 必须创建 DB session** | 否则历史消息加载时找不到 session，聊天窗口空白。v1 已修复 |
| **Sidebar 删除后必须导航离开** | `router.replace()` 跳转到其他页面，否则停留在已删除的会话页面会报错 |
| **`isJson` 标志** | 恋爱大师用纯文本流式（`isJson=false`），其他 Agent 用 JSON 事件流（`isJson=true`）。前端必须区分处理 |

### 5.4 Agent 架构相关

| 坑 | 说明 |
|---|---|
| **YuManus 必须用 per-request 创建** | 旧 `@Component` 单例模式会导致状态污染（messageList 残留、sessionId 混乱）。`YuManusAgent` 每次请求 `new`，不注册为 Spring Bean |
| **Brave Search 工具严格隔离** | 只有 YuManusAgent 加载 brave-search 工具，其他 Agent 不加载。`buildYuManusTools()` 通过 `braveSearchRateLimiter.isBraveSearchTool()` 过滤 |
| **Lombok `@Data` + 继承** | 子类必须加 `@EqualsAndHashCode(callSuper = true)`，否则 Lombok 会报错 |
| **`@Component` 移除后 Lombok** | `YuManus.java` 移除 `@Component` 后，Lombok 的 `@Slf4j`/`@Data` 可能需要补充 `import lombok.*` |

### 5.5 iText PDF 相关

| 坑 | 说明 |
|---|---|
| **iText 9 API 变更** | 用 `setFont()` 代替 `setBold()`，用 `setFont("monospace")` 代替 `setFontFamily("monospace")` |

---

## 六、项目关键文件速查

```
ry-ai-agent/
├── src/main/java/com/ry/ryaiagent/
│   ├── agent/
│   │   ├── BaseAgent.java                    # 抽象基类，runFlux() + jsonEvent/emitSinkEvent
│   │   ├── ReActAgent.java                   # ReAct 循环抽象
│   │   ├── ToolCallAgent.java                # 工具调用 Agent（thinkForStream/actForStream）
│   │   ├── YuManusAgent.java                 # 通用兜底 Agent（per-request，Brave Search）
│   │   ├── YuManus.java                      # 旧版 @Deprecated，保留参考
│   │   ├── academic/                         # 学术研究员 Agent + Config
│   │   ├── code/                             # 代码工匠 Agent + Config
│   │   ├── model/                            # AgentState 等模型
│   │   └── router/
│   │       ├── AgentOrchestrator.java        # 编排器（串行协作 + routeToGeneral）
│   │       ├── AgentRouter.java              # LLM 路由分类
│   │       └── BraveSearchRateLimitInterceptor.java  # Brave Search 限流
│   ├── controller/
│   │   ├── AgentController.java              # 代码/学术 Agent SSE 接口
│   │   ├── AiController.java                 # 恋爱大师 + YuManus 接口
│   │   ├── RouterAgentController.java        # 路由分发接口
│   │   └── SessionController.java            # 会话 CRUD
│   ├── rag/                                  # RAG 知识库
│   ├── tools/                                # 工具类
│   └── service/                              # SessionService 等
├── src/main/resources/
│   ├── application.yml                       # 主配置
│   ├── mcp-servers.json                      # MCP 服务器配置
│   ├── prompts/                              # Agent System Prompt
│   └── db/migration/                         # Flyway 迁移脚本
├── ry-ai-agent-frontend/
│   └── src/
│       ├── components/
│       │   ├── ChatView.vue                  # 主聊天界面
│       │   ├── ChatWindow.vue                # 消息渲染（agent_source 图标）
│       │   └── Sidebar.vue                   # 侧边栏（会话列表 + Agent 入口）
│       ├── views/                            # 页面
│       ├── api/                              # 后端 API 封装
│       └── stores/                           # Pinia 状态管理
├── docs/
│   ├── design/                               # 设计文档
│   └── test/                                 # 测试报告
└── scripts/test/                             # 测试脚本
```

---

## 七、RDS 连接信息

- Host: `pgm-2ze35dr08wjkom718o.rwlb.rds.aliyuncs.com:5432/vector_rag`
- User: `academic_user`
- Password: `Ry123+++`（YAML 中需双引号）
- IDEA 直连，无需 SSH 隧道
- **部署线上必须换新 RDS 实例**

---

## 八、下一步计划

1. **测试验证 v3 之后的改动**：YuManusAgent + Brave Search MCP + BraveSearchRateLimitInterceptor，验证后提交打 tag `v4`
2. **部署上线前必须解决**：RDS 隔离、user_id 用户数据隔离、文件路径硬编码
3. **CodeExecutionTool Docker 沙箱迁移**：从本地降级模式迁移到云服务器 Docker
4. **Brave Search 生产部署**：从 Stdio 模式切换到 SSE/Streamable-HTTP 模式
5. **Spring AI DashScope `responseData()` 双重转义**：关注 Spring AI 后续版本修复

---

## 九、部署上线提醒（老板要求：每次部署前必须提醒）

1. **RDS 隔离**：本地和云服务器共用同一 RDS → 无用户隔离，别人能看到你的会话。部署线上必须换全新 RDS 实例，隔离本机测试数据。后续需加 user_id 做多用户隔离。
2. **文件路径硬编码**：严禁写死 Windows `D:\` 路径，工作目录必须通过 yml 配置。PDF 导出文件存云服务器磁盘目录，不存数据库；网页下载是后端读取磁盘文件流式下发给浏览器。
3. **用户数据隔离**：当前 agent_session 表无 user_id 字段，无用户隔离。上线前必须解决。
