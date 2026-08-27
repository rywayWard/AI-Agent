# ry-ai-agent 架构设计复盘文档

> 对每一个关键设计决策回答三个问题：**为什么这样设计？** / **该方案带来的好处** / **当前设计可优化点 & 潜在短板**

---

## 决策 1：为什么选择 Spring-AI @Tool 实现 Skill，而不用独立 MCP 服务

### 设计现状

```java
// PdfParseSkill — 进程内 @Tool
@Component
public class PdfParseSkill {
    @Tool(description = "Extract plain text from a PDF file...")
    public String parsePdfText(@ToolParam(...) String filePath) { ... }
}

// ReferenceFormatSkill — 进程内 @Tool
@Component
public class ReferenceFormatSkill {
    @Tool(description = "Format an arXiv paper reference in GB/T 7714...")
    public String formatArxivReference(@ToolParam(...) String arxivId) { ... }
}
```

Skill 以 `@Component` + `@Tool` 注解直接注册在 Spring Boot 进程内，通过 `ToolCallbacks.from(skillInstance)` 转为 `ToolCallback[]` 注入 Agent。只有高德地图走 MCP stdio 子进程。

### 为什么这样设计

| 因素 | @Tool 进程内 | MCP 独立服务 |
|------|-------------|-------------|
| 部署复杂度 | 零额外进程，JAR 包即全量 | 每个工具需独立 Node/Python 进程 + 进程管理 |
| 调用延迟 | 纳秒级方法调用 | 毫秒~秒级 JSON-RPC over stdin/stdout |
| 依赖共享 | 共享 Spring 容器（WorkspaceConfig、AcademicKnowledgeBase、SessionService） | 需重新实现或暴露 HTTP/RPC 接口 |
| 文件访问 | 直接读取 WorkspaceConfig 管理的本地文件 | 需额外解决文件系统隔离/挂载 |
| 资源开销 | 共享 JVM 堆 | 每个子进程 50~200MB 内存（2核4GB 服务器承受不起多个） |

核心原因：**PDF 解析、参考文献格式化这些 Skill 需要访问本地文件系统和向量库**，它们天然依赖 `WorkspaceConfig`、`AcademicKnowledgeBase` 等 Spring Bean。拆成 MCP 意味着这些依赖要么复制一份，要么暴露 HTTP API —— 在 2 核 4GB 服务器上成本远大于收益。

高德地图之所以用 MCP，是因为它**不需要任何本地资源**，只是调外部 HTTP API，且官方提供了现成的 `@amap/amap-maps-mcp-server` npm 包——拿来即用，零开发成本。

### 好处

1. **零运维开销**：不需要管理额外进程（supervisor / pm2 / systemd），不会出现子进程崩溃后工具不可用
2. **极低调用延迟**：方法调用 vs JSON-RPC 序列化+反序列化+进程间通信
3. **天然共享安全机制**：`WorkspaceConfig.validatePathBelongsToUser()`、文件黑名单、路径穿越检测 —— 所有 Skill 共用同一套安全防线，不存在 MCP 服务绕过校验的风险
4. **开发效率高**：写一个 `@Component` + `@Tool` 方法即可，不需要写 MCP server 的 JSON Schema、启动脚本、错误处理协议

### 可优化点 & 短板

| 短板 | 说明 | 改进方向 |
|------|------|---------|
| **强耦合 Spring Boot 进程** | 如果某个 Skill（如 PDF 解析）CPU 密集或 OOM，会拖垮整个 JVM | 可将 CPU 密集型 Skill 抽成 MCP，用进程隔离做故障爆炸半径控制 |
| **无法独立迭代** | 修改 Skill 需要重新部署整个 JAR | 对频繁变更的工具（如适配新 API），可考虑 MCP 化独立发布 |
| **缺少工具级限流** | @Tool 方法没有独立的 QPS/并发限制 | 可在 ToolCallAgent.actForStream() 中增加 per-tool 令牌桶 |
| **@Tool description 是 Agent 唯一决策依据** | 如果描述不精确，LLM 会选错工具 | 需要持续迭代 description 文案，或引入工具选择的 few-shot 示例 |

---

## 决策 2：多智能体采用提示词循环驱动（nextStepPrompt），而不是硬编码流程

### 设计现状

```java
// BaseAgent 核心属性
private String nextStepPrompt;    // 每步注入的引导提示词

// ToolCallAgent.thinkForStream() —— 每次循环开始注入
if (StrUtil.isNotBlank(getNextStepPrompt())) {
    UserMessage userMessage = new UserMessage(getNextStepPrompt());
    getMessageList().add(userMessage);
}
// → LLM 看到累积历史 + nextStepPrompt → 自主决定调用哪个工具或结束
```

三个 Agent 的 nextStepPrompt 风格差异明显：

| Agent | nextStepPrompt 策略 | 效果 |
|-------|-------------------|------|
| AcademicResearcherAgent | **9 条工具选项详细罗列**（searchKnowledgeBase / searchPapers / parsePDF / parsePdfText / storePdfToVector / generateReport / formatArxivReference / JSON直接输出 / doTerminate） | LLM 有充分选择空间，但偶尔"只描述不执行" |
| CodeCraftsmanAgent | **CRITICAL RULES 强制调工具**（"ALWAYS call a tool. NEVER just output text"、"Announcing without executing is FORBIDDEN"） | 倒逼 LLM 每步必须 action，减少空转 |
| YuManusAgent | **简洁引导**（"Based on the above, what is your next action?"） | 最小约束，通用兜底 |

### 为什么这样设计

**ReAct（Reasoning + Acting）范式**的核心假设：LLM 是"足够智能的规划器"——它看到历史对话+当前状态，自己决定下一步做什么比硬编码状态机更灵活。

如果硬编码流程：
```
搜索论文 → 解析PDF → 切片入库 → 生成报告   // 固定4步
```
用户说"帮我搜一下 Transformer 相关论文" → 不需要生成报告，但硬编码流程会强制走完 4 步。

而 nextStepPrompt 驱动：
- 用户说"搜论文" → LLM 在 step1 调 searchPapers，step2 看到结果后判断不需要生成报告 → 直接 doTerminate
- 用户说"写一份关于 GNN 的综述报告" → LLM 会在 step1 搜索、step2 再搜补充、step3 格式化参考文献、step4 生成报告 → 4~5 步灵活执行

### 好处

1. **灵活应对不同意图**：同一个 Agent 可以处理简单查询（1~2 步）和复杂任务（10+ 步），不需要写 if-else 分支
2. **Agent 间行为差异靠 prompt 表达**：CodeCraftsman 的"强制行动" vs Academic 的"详细选项列表" —— 不改一行 Java 代码，只改 prompt 文本
3. **可中断恢复**：LLM 每步都看到完整历史，即使中途出错也能从上一步恢复（`extractRecoveryContent()`）
4. **新增工具零代码改动**：只要在 nextStepPrompt 文本里加一行说明，LLM 就会自动使用新工具

### 可优化点 & 短板

| 短板 | 说明 | 改进方向 |
|------|------|---------|
| **token 浪费** | 每步注入完整 nextStepPrompt（学术版约 400 tokens），15 步消耗 6000 tokens 仅用于引导 | 可改为"精简版 nextStepPrompt + 首次完整版"，后续只注入缩略 |
| **LLM 不一定遵守** | 即使写了"ALWAYS call a tool"，qwen-plus 偶尔仍会输出纯文本不调工具，浪费一步 | 可在 thinkForStream() 返回 false 时，自动注入"你必须调用工具"的追加提示，再给一次机会 |
| **无结构化规划** | LLM 不做全局规划——每步只看历史决定下一步，可能走弯路 | 可在首步增加 Plan 阶段：LLM 先输出执行计划（JSON），后续按计划执行 |
| **nextStepPrompt 硬编码在 Java 中** | 修改需要重新编译部署 | 可抽取到 yml 或外部 prompt 文件（类似 systemPrompt 已用 `prompts/` 目录） |
| **跨步状态管理缺失** | Agent 靠 messageList 维护状态，长对话 context window 可能溢出 | 可增加摘要压缩机制（如每 5 步用 LLM 压缩历史） |

---

## 决策 3：PDF 文件隔离存储在 workspace + 用户目录方案

### 设计现状

```
路径模板：{basePath}/{userId}/{agentType}/...
示例：    /opt/ry-ai-agent/workspace/user1/academic-researcher/papers/2302.05922.pdf
          /opt/ry-ai-agent/workspace/user1/code-craftsman/files/main.py
          /opt/ry-ai-agent/workspace/default/academic-researcher/reports/report_20260825.pdf
```

三层安全防线：

```java
// 防线1：文件名正则 + 黑名单 + 路径穿越检测
if (trimmed.contains("..")) return "Error: Path traversal not allowed";
if (!SAFE_FILENAME_REGEX.matcher(fileName).matches()) return "Error: Invalid filename";

// 防线2：resolveAndValidate() 路径规范化
Path resolved = Paths.get(baseDir, trimmed).toAbsolutePath().normalize();

// 防线3：workspaceConfig.validatePathBelongsToUser() 跨用户越权检测
String allowedBase = getUserWorkspacePath(userId, agentType);
if (!normalizedTarget.startsWith(allowedBase)) return "Access denied";
```

### 为什么这样设计

**核心矛盾**：多用户共享一台服务器，PDF/代码文件需要落盘（向量库入库前必须先解析文件），但必须防止用户 A 读取用户 B 的文件。

为什么不存数据库？
- PDF 文件 10~50MB，存 PostgreSQL BLOB 会导致数据库膨胀、备份困难
- 代码执行沙箱需要文件系统路径（`python3 main.py`），数据库 BLOB 无法直接执行

为什么不存对象存储（OSS/COS）？
- 当前 2 核 4GB 单机部署，引入 OSS 增加外部依赖和费用
- 代码执行沙箱需要本地文件，OSS 需要先下载再执行，增加延迟

### 好处

1. **多租户安全隔离**：每个用户只能访问自己目录，`validatePathBelongsToUser()` 一次调用即可校验
2. **Agent 类型隔离**：`academic-researcher/papers/` vs `code-craftsman/files/` 避免文件名冲突
3. **磁盘操作简单**：标准 Java NIO `Files.read()/write()`，无需额外 SDK
4. **定时清理**：`WorkspaceCleanupSchedule` 按天数自动清理过期文件（默认 7 天）
5. **路径返回相对路径**：`FileUploadController` 返回 `papers/xxx.pdf` 而非绝对路径，不泄露服务器目录

### 可优化点 & 短板

| 短板 | 说明 | 改进方向 |
|------|------|---------|
| **磁盘空间无上限** | 恶意用户可上传大量 PDF 占满磁盘 | 增加每用户磁盘配额（du 命令统计 + 上传前检查） |
| **PdfParseSkill 的 validateInWorkspace() 未走 WorkspaceConfig** | Skill 自己做了一次 basePath 校验，和 WorkspaceConfig 的 `validatePathBelongsToUser()` 逻辑重复但不同 | 统一为 WorkspaceConfig 一条校验链路 |
| **无文件加密** | 所有用户文件明文存储在磁盘上，服务器被入侵则数据泄露 | 对敏感文件可增加 AES 加密存储 |
| **单机存储无冗余** | 磁盘损坏 = 数据丢失 | 可增加 rclone 定时备份到 COS/OSS |
| **DEFAULT_USER_ID fallback** | 未传 userId 时 fallback 为 "default"，所有未认证用户共享目录 | 生产环境应强制要求 userId，去掉 fallback |

---

## 决策 4：PGVector 向量库和业务数据库分离存储思路

### 设计现状

```
┌─────────────────────────────────────────┐
│  阿里云 RDS PostgreSQL（同一实例）         │
│                                         │
│  业务表（public schema）                  │
│  ├── agent_session    会话元数据          │
│  ├── session_message  对话消息            │
│  └── app_user         用户账号            │
│                                         │
│  向量表（public schema）                  │
│  ├── love_app_vectors  恋爱大师知识库      │
│  └── academic_vectors  学术研究知识库      │
│                                         │
│  扩展：pgvector（COSINE_DISTANCE + HNSW） │
└─────────────────────────────────────────┘
```

两个独立的 PgVectorStore Bean：

```java
// LoveAppVectorStoreConfig
@Bean("loveAppVectorStore") @Primary
PgVectorStore → table=love_app_vectors, 1536 dims

// AcademicVectorStoreConfig
@Bean("academicVectorStore") @Qualifier
PgVectorStore → table=academic_vectors, 1536 dims
```

### 为什么这样设计

**不是物理分离，而是逻辑分离（同实例不同表）**。

为什么不拆成两个数据库实例？
- RDS 基础版 1 核 2GB 月费 ¥172.80，多一个实例就多一倍费用
- 业务数据和向量数据共享 HikariCP 连接池（最大 10 连接），避免连接数翻倍
- Flyway 统一管理所有表结构

为什么分表？
- `love_app_vectors`：全局共享知识库，所有用户共用，启动时从 `classpath:document/*.md` 加载
- `academic_vectors`：**按 sessionId 隔离**，每条文档带 `metadata.sessionId` 过滤，不同研究项目互不干扰
- 分表可以独立设置索引参数（`love_app` 用 similarity 0.5/top3，`academic` 用 0.7/top5）

为什么不存独立向量数据库（Milvus/Qdrant/Weaviate）？
- 单机 2 核 4GB，跑不动额外向量数据库进程
- 数据量级在万级以下，PGVector + HNSW 索引性能足够
- 减少运维复杂度（RDS 自带 pgvector 扩展，无需额外部署）

### 好处

1. **统一基础设施**：业务表 + 向量表共享 PostgreSQL，零额外部署
2. **事务一致性**：`session_message` 写入和 `academic_vectors` 入库可以（理论上）在同一事务中
3. **@Primary + @Qualifier 清晰分治**：LoveApp 默认注入 `loveAppVectorStore`，Academic 显式注入 `academicVectorStore`，不会混淆
4. **HNSW 索引**：pgvector 原生支持 HNSW 近似检索，万级数据延迟 <10ms
5. **备份恢复统一**：`pg_dump` 一次导出所有表

### 可优化点 & 短板

| 短板 | 说明 | 改进方向 |
|------|------|---------|
| **向量表和业务表争抢 CPU/内存** | HNSW 索引构建和检索是 CPU 密集型，和业务查询共享 1 核 | 数据量超过 100 万条时，应拆到独立 RDS 实例 |
| **pgvector 不支持增量索引更新** | 新增向量后 HNSW 索引需要手动 REINDEX | 可定期 `REINDEX TABLE academic_vectors` 或换 IVFFlat |
| **DashScope embedding API 限流** | 批量入库每批 25 条，大批量文档耗时较长 | 可改为异步+消息队列，或本地部署 embedding 模型 |
| **sessionId 过滤在 SQL 层而非索引层** | `metadata->>'sessionId' = ?` 无法用 HNSW 索引加速 | 可将 sessionId 拆为独立列 + 复合索引 |
| **无向量数据生命周期管理** | academic_vectors 只有 `deleteBySourceAndSession()` 手动清理 | 可增加 TTL 字段 + 定时清理（类似 workspace 文件清理） |
| **1536 维向量存储空间大** | 每条向量约占 6KB，10 万条 = 600MB | 可用 Matryoshka 维度压缩或换 1024 维模型 |

---

## 决策 5：SSE 流式输出方案选型

### 设计现状

```
前端 EventSource
      ↕ SSE (text/event-stream)
RouterAgentController
      ↓ Flux<String> (JSON 事件)
Agent.runFlux()
      ↓ Flux.create(sink -> { Schedulers.boundedElastic().schedule(...) })
ToolCallAgent.thinkForStream(sink) → emitSinkEvent(sink, "thinking", ...)
                  ↓
ToolCallAgent.actForStream(sink)  → emitSinkEvent(sink, "tool_result", ...)
                  ↓
Agent.getFinalAnswer()            → emitSinkEvent(sink, "answer", ...)
                  ↓
sink.complete()                   → emitSinkEvent(sink, "done", ...)
```

事件 JSON 结构：
```json
{"type":"thinking","content":"正在分析问题...","step":1,"timestamp":"2026-08-25 10:30:00"}
{"type":"tool_call","content":"Tool: searchPapers, Args: {...}","step":1,"toolName":"searchPapers","timestamp":"..."}
{"type":"tool_result","content":"📚检索论文｜命中 5 篇","step":1,"toolName":"searchPapers","detail":"{原始JSON}","timestamp":"..."}
{"type":"answer","content":"根据检索结果...","step":3,"timestamp":"..."}
{"type":"done","content":"Research completed","step":3,"timestamp":"..."}
```

### 为什么这样设计

三个候选方案对比：

| 方案 | 优点 | 缺点 | 选型 |
|------|------|------|------|
| **WebSocket** | 双向通信、二进制帧 | 需要维护连接状态、断线重连复杂、SSE 足够时杀鸡用牛刀 | ❌ |
| **SseEmitter（Spring MVC）** | 简单易用 | 阻塞 Servlet 线程、不支持 Reactive 背压、超时管理粗糙 | ❌ |
| **Flux + ServerSentEvent（WebFlux）** | Reactive 背压、非阻塞、`doOnCancel()` 自然支持取消 | 需要 `Schedulers.boundedElastic()` 避免阻塞 | ✅ |

选择 `Flux.create + FluxSink` 的关键原因：
1. **ReAct 循环是阻塞的**：`chatClient.prompt().call()` 是同步调用，必须在 `boundedElastic` 线程池执行
2. **FluxSink 实时推送**：每一步 think/act 完成立即 `sink.next()`，不等整个循环结束
3. **doOnCancel 支持中断**：前端关闭 EventSource → `doOnCancel()` → `agent.setCancelled(true)` → ReAct 循环检查 `isCancelled()` 后退出

### 好处

1. **逐步可见**：thinking → tool_call → tool_result → answer，用户实时看到 Agent 的"思考过程"
2. **非阻塞**：boundedElastic 线程不占 Servlet 线程，Tomcat 默认 200 线程不会被长连接耗尽
3. **取消机制**：`volatile boolean cancelled` + 每步检查，用户可以中途停止
4. **统一事件协议**：7 种固定事件类型，前端解析逻辑一致
5. **detail 双层展示**：`content`（摘要）给用户看，`detail`（原始数据）折叠展示，兼顾可读性和完整性

### 可优化点 & 短板

| 短板 | 说明 | 改进方向 |
|------|------|---------|
| **手动 JSON 拼接** | `BaseAgent.jsonEvent()` 用 StringBuilder 手拼 JSON，不支持嵌套对象 | 可用 Jackson ObjectMapper 替换，避免转义错误 |
| **thinking 事件假实时** | `emitSinkEvent(sink, "thinking", "正在分析问题...")` 在 LLM 调用前推送，不是真正的"思考流" | 可改用 `chatClient.prompt().stream()` 获取 token-level 流式，推送真实 thinking |
| **answer 一次性推送** | 最终答案整条推送，长回答（5000+ 字）前端等待时间长 | 可改为 answer 也 token-level 流式推送（type=answer_chunk + answer_end） |
| **无事件压缩** | 大工具返回（如 searchPapers 20 篇论文）的 detail 可达 10KB+ | 可在前端增加虚拟滚动，或后端截断 detail 长度 |
| **boundedElastic 线程池无上限** | 默认 10 * CPU 核数 = 20 线程，高并发下可能创建过多 | 可配置 `Schedulers.newBoundedElastic()` 限制上限 |
| **错误事件信息脱敏不彻底** | `SecurityErrorSanitizer.sanitize()` 只处理路径和系统属性 | 可增加对 API Key、数据库连接串等敏感信息的正则过滤 |

---

## 决策 6：ToolResultFormatter 统一格式化工具返回结果的设计

### 设计现状

```java
// ToolResultFormatter.java — 静态工具类
public static String formatSummary(String toolName, String rawData) {
    return switch (toolName) {
        case "searchKnowledgeBase" -> "📖知识库检索｜召回 " + count + " 条片段";
        case "searchPapers"        -> "📚检索论文｜命中 " + count + " 篇";
        case "generateReport"      -> "📝报告生成成功｜PDF｜" + filePath;
        case "readFile"            -> "📂文件读取成功｜" + filePath;
        case "writeFile"           -> "✅文件写入成功｜" + filePath;
        case "executeCode"         -> "⚡代码执行成功｜Python｜耗时 120ms";
        case "parsePdfText"        -> "📄PDF文本提取成功｜15 页｜32000 字符";
        case "storePdfToVector"    -> "✅文档已切片存入向量库｜12 个分片";
        case "doTerminate"         -> "✅任务结束";
        default                    -> rawData.substring(0, 80) + "...";
    };
}

// + sanitizeToolCallArgs() 路径脱敏
public static String sanitizeToolCallArgs(String argsJson) {
    // filePath 字段的磁盘路径 → 纯文件名
}
```

使用位置：
```java
// ToolCallAgent.thinkForStream() — tool_call 事件脱敏
String sanitizedArgs = ToolResultFormatter.sanitizeToolCallArgs(toolCall.arguments());

// ToolCallAgent.actForStream() — tool_result 事件摘要
String summary = ToolResultFormatter.formatSummary(response.name(), rawResult);
emitSinkEvent(sink, EVENT_TOOL_RESULT, summary, stepNumber, response.name(), rawResult);
```

### 为什么这样设计

**核心问题**：工具返回的原始数据是给 LLM 看的（JSON 格式，可能包含服务器路径、大量文本），但 SSE 推到前端需要人类可读的摘要。

如果不在推送前格式化：
- 前端会显示 `"Tool searchPapers result: {\"results\":[{\"title\":\"...\",\"authors\":[...],\"abstract\":\"...\"},...]}}"`——用户看不懂
- 服务器绝对路径（如 `D:/workspace/user1/...`）会泄露到前端

设计为**集中式静态方法**而非分散在各 Tool 内部：
- 各 Tool 只返回业务数据（不关心展示格式）
- 格式化逻辑集中在一处，方便统一修改展示风格
- 脱敏逻辑和格式化逻辑内聚在同一类中

### 好处

1. **关注点分离**：Tool 只负责业务逻辑（解析 PDF / 搜索论文），Formatter 负责展示层
2. **统一风格**：所有工具结果用 emoji + 中文摘要，前端展示一致
3. **路径脱敏**：`sanitizeToolCallArgs()` 把 `D:/workspace/...` 替换为纯文件名，防止服务器目录泄露
4. **content + detail 双层**：SSE 事件 `content` 放摘要，`detail` 放原始数据——前端默认显示摘要，点击展开看完整数据
5. **新增工具只需加 case**：在 `formatSummary` 的 switch 中增加一行即可

### 可优化点 & 短板

| 短板 | 说明 | 改进方向 |
|------|------|---------|
| **switch-case 不易扩展** | 每增加一个 Tool 需修改 ToolResultFormatter，违反 OCP | 可用策略模式：每个 Tool 注册自己的 `ResultFormatter`，ToolResultFormatter 做 Dispatcher |
| **内容与格式耦合** | 部分 Tool 返回纯文本（如 PdfParseSkill 返回 `PDF parsed successfully.\nPages: 15\n...`），Formatter 用正则提取关键字段 | 可约定 Tool 返回统一 JSON 格式（含 success/message/count 等标准字段），Formatter 只解析标准字段 |
| **emoji 兼容性** | 部分终端/浏览器可能不显示 emoji | 可增加配置开关：emoji 模式 / 纯文本模式 |
| **脱敏只覆盖 filePath** | 其他字段（如 code、query）可能也含敏感信息 | 可增加 `sanitizeContent()` 通用脱敏方法，支持多字段规则 |
| **无法国际化** | 摘要硬编码中文 | 可抽取 i18n 资源文件，支持中英文切换 |

---

## 决策 7：环境变量注入高德 API Key，密钥管理方案

### 设计现状

```yaml
# application.yml — 全部密钥通过 ${ENV_VAR:默认值} 注入
spring:
  ai:
    dashscope:
      api-key: ${DASHSCOPE_API_KEY:}           # 无默认值，缺失会报错
    mcp:
      client:
        stdio:
          connections:
            amap-maps:
              command: ${MCP_NPX_CMD:npx.cmd}   # Windows 默认 npx.cmd
              env:
                AMAP_MAPS_API_KEY: ${AMAP_MAPS_API_KEY:}  # 传给 MCP 子进程

app:
  auth:
    jwt-secret: ${JWT_SECRET:changeme-please-use-a-strong-random-string-at-least-32-chars}
    admin-username: ${ADMIN_USERNAME:admin}
    admin-password: ${ADMIN_PASSWORD:admin123}
  search:
    api-key: ${SEARCH_API_KEY:}
```

部署时通过 `.env` 文件或 `docker-compose.yml` 的 `environment` 注入：
```yaml
# docker-compose.yml
environment:
  - DASHSCOPE_API_KEY=sk-5aa9afb445594f5a86c5a7d797264ce3
  - AMAP_MAPS_API_KEY=2698c7eeec48cde69f93ceaea943de13
  - JWT_SECRET=your-secure-random-string-here
```

### 为什么这样设计

**Spring Boot 外部化配置优先级**：环境变量 > application.yml > 默认值

密钥不在代码中硬编码的原因：
1. **代码仓库安全**：`.java` / `.yml` 文件会进入 Git，密钥硬编码 = 任何人看到源码就能拿到 API Key
2. **环境差异化**：开发/测试/生产使用不同 Key，不能写死
3. **轮换便利**：换 Key 只需修改环境变量重启，不需要改代码重新编译

高德 API Key 为什么要传给 MCP 子进程：
- `@amap/amap-maps-mcp-server` 是独立 Node.js 进程，它自己调高德 API 需要 Key
- Spring AI MCP Client 启动子进程时，通过 `env` 配置将 Key 注入子进程环境变量
- 子进程读到 `process.env.AMAP_MAPS_API_KEY` 后发起 HTTP 请求

### 好处

1. **零代码修改部署**：换 Key / 换模型 / 换数据库，只改环境变量
2. **Git 安全**：`application-local.yml` 被 `.gitignore` 排除，`.env` 文件不入库
3. **Docker 原生支持**：`docker-compose.yml` 的 `environment` 字段直接映射为容器内环境变量
4. **MCP 子进程隔离**：高德 Key 只在 MCP 子进程环境中可见，Java 主进程不直接使用，降低泄露面
5. **缺省值安全**：JWT_SECRET 有弱默认值但 `JwtUtil` 拒绝短密钥启动，`DASHSCOPE_API_KEY` 无默认值缺失直接报错

### 可优化点 & 短板

| 短板 | 说明 | 改进方向 |
|------|------|---------|
| **JWT_SECRET 有弱默认值** | `changeme-please-use-...` 虽然 JwtUtil 做了长度校验（≥32 字符），但开发者可能不换 | 可去掉默认值，缺失直接拒绝启动（和 DASHSCOPE_API_KEY 同策略） |
| **ADMIN_PASSWORD 默认 admin123** | 生产环境如果忘记改，严重安全隐患 | 可在 UserService.ApplicationRunner 中检测默认密码，打印 WARN 日志或拒绝启动 |
| **MCP 子进程 env 明文** | `docker-compose.yml` 中 AMAP_MAPS_API_KEY 明文写入 | 可使用 Docker secrets（`/run/secrets/`）或 Vault 注入 |
| **缺少密钥轮换机制** | 换 Key 需要重启容器 | 可增加 `/actuator/refresh` 端点 + @RefreshScope，运行时刷新 |
| **无密钥泄露检测** | 如果 Key 意外出现在日志或 SSE 事件中，无法自动发现 | 可增加日志脱敏过滤器（正则匹配 Key 格式并替换为 ***） |
| **CORS_ALLOWED_ORIGINS 硬编码** | 多个 localhost 端口写死在 yml 中 | 生产环境应只配正式域名，dev profile 用通配符 |
| **本地 .env 文件无加密** | 开发者在本地 `.env` 存明文 Key | 可引入 sops / age 加密 `.env`，或用操作系统密钥管理（Windows DPAPI / macOS Keychain） |

---

## 附录：7 项设计决策总览

| # | 设计决策 | 核心权衡 | 当前评价 |
|---|---------|---------|---------|
| 1 | @Tool 进程内 vs MCP 子进程 | 部署简洁 vs 故障隔离 | ✅ 当前万级数据量合适，CPU 密集型 Skill 后续可拆 MCP |
| 2 | nextStepPrompt 驱动 vs 硬编码流程 | 灵活性 vs 确定性 | ⚠️ 灵活但 token 消耗高，LLM 偶尔不遵守约束 |
| 3 | workspace + userId 目录隔离 | 简单高效 vs 存储上限/加密 | ⚠️ 安全机制到位但缺少配额和加密 |
| 4 | PGVector 同实例分表 vs 独立向量库 | 成本低 vs 性能隔离 | ✅ 万级数据量足够，超 100 万条需拆分 |
| 5 | Flux + ServerSentEvent SSE | 实时流式 vs 实现复杂度 | ✅ 选型正确，但手动 JSON 拼接和假实时 thinking 可优化 |
| 6 | ToolResultFormatter 集中格式化 | 统一展示 vs OCP 违反 | ⚠️ 实用但扩展性差，后续应改策略模式 |
| 7 | 环境变量注入密钥 | 零代码部署 vs 密钥安全深度 | ⚠️ 基本安全但缺少轮换、加密存储、泄露检测 |
