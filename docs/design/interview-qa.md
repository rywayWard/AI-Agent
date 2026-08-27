# ry-ai-agent 面试问答手册

> 基于项目全部代码分析生成，覆盖架构设计、实现细节、权衡取舍、问题排查四大维度。

---

## 一、项目整体 & 架构

### Q1：用一句话介绍这个项目？

**A**：基于 Spring Boot 3.4 + Spring AI 1.0 构建的多智能体 AI 协作平台，4 个垂直 Agent（学术研究员、代码工匠、恋爱大师、通用助手）通过 LLM 意图路由分发，支持 ReAct 自主决策、多 Agent 串行协作、PGVector RAG 知识库检索、MCP 工具调用，SSE 实时流式输出，全 Docker 容器化部署。

### Q2：为什么选择 Spring AI 而不是 LangChain4j？

**A**：三个原因——

1. **生态集成**：Spring AI 原生融入 Spring Boot 体系，ChatClient / ToolCallbacks / Advisors / MCP Client 都以 Bean 方式注册，和 Spring Security / Spring WebFlux 无缝衔接，不需要手动桥接。
2. **DashScope 官方支持**：`spring-ai-alibaba-starter` 是阿里云官方维护的，DashScope ChatModel 直接注入，模型切换改一行 yml。LangChain4j 的 DashScope 集成是社区维护的，更新滞后。
3. **工具调用机制灵活**：Spring AI 支持 `internalToolExecutionEnabled=false` 关闭自动执行，让我在 ToolCallAgent 中手动控制工具调用流程并推送 SSE 事件。LangChain4j 当时的工具调用回调机制不支持这种精细控制。

### Q3：项目的技术栈选型依据？

**A**：

| 组件 | 选型 | 原因 |
|------|------|------|
| 框架 | Spring Boot 3.4 | Java 17+ 生态成熟，WebFlux 支持 SSE |
| AI 框架 | Spring AI 1.0 | DashScope 官方支持，工具调用可控 |
| LLM | qwen-plus (DashScope) | 中文能力强，价格低（¥0.8/M tokens），API 稳定 |
| 向量库 | pgvector on PostgreSQL | 不用额外部署，HNSW 索引万级数据足够 |
| 前端 | Vue 3 + Vite | 轻量，SSE EventSource 原生支持 |
| 部署 | Docker Compose | 宿主机零依赖，JAR + Nginx + MCP 三个容器 |

### Q4：你的 Agent 继承体系怎么设计的？为什么不直接用 Spring AI 的 ChatClient？

**A**：四层继承：`BaseAgent`（SSE 事件、状态管理）→ `ReActAgent`（think/act 抽象）→ `ToolCallAgent`（手动工具执行 + SSE 推送）→ 具体 Agent（Academic/CodeCraftsman/YuManus）。

直接用 ChatClient 的问题：
1. ChatClient 的工具调用是自动执行的（`internalToolExecutionEnabled=true`），我无法在每步之间推送 SSE 事件给前端
2. ChatClient 没有步骤计数、状态管理、取消机制
3. 多步 ReAct 循环需要自己维护 messageList，ChatClient 只做单次对话

所以我在 ToolCallAgent 中关闭自动执行（`internalToolExecutionEnabled=false`），用 `ToolCallingManager.executeToolCalls()` 手动执行，每步推送 thinking/tool_call/tool_result 事件。

---

## 二、Agent 框架 & ReAct

### Q5：nextStepPrompt 是怎么驱动 Agent 循环执行的？

**A**：核心机制——每次 `thinkForStream()` 开头，将 nextStepPrompt 作为新的 `UserMessage` 注入 messageList。LLM 看到的上下文是：原始用户问题 + 所有历史工具调用/结果 + nextStepPrompt 引导。LLM 基于这个上下文自主决定下一步调哪个工具或结束。

关键设计差异：
- **学术研究员**：9 条工具选项详细罗列，给 LLM 充分选择空间
- **代码工匠**：CRITICAL RULES 强制"ALWAYS call a tool, NEVER just describe"，倒逼 LLM 每步必须 action
- **通用助手**：简洁引导"Based on the above, what is your next action?"

### Q6：LLM 不遵守 nextStepPrompt 约束怎么办？比如它只描述不调用工具？

**A**：实际确实会遇到。我的应对：

1. **Prompt 端**：代码工匠的 nextStepPrompt 用了强制性语言："ALWAYS call a tool"、"Announcing without executing is FORBIDDEN"，比学术研究员的温和引导更有效
2. **学术研究员**：加了自检规则："IMPORTANT: Before calling doTerminate, if you mentioned you would output X, Y, Z, you MUST include the full X, Y, Z content in your final reply. Never announce without executing"
3. **代码层面**：`thinkForStream()` 返回 false（LLM 没调工具）时直接 break 退出循环，不浪费额外步骤

**可优化方向**：thinkForStream 返回 false 时，可自动注入追加提示"你必须调用工具"再给一次机会，目前还没实现。

### Q7：为什么 Agent 是 per-request 创建而不是单例？

**A**：Agent 内部维护 `messageList`（对话历史）、`state`（运行状态）、`currentStep`（步骤计数）、`cancelled`（取消标志）——这些都是请求级状态，多个请求共享会导致：
- messageList 混乱：用户 A 的历史出现在用户 B 的上下文中
- state 冲突：一个请求把 Agent 置为 RUNNING，另一个请求看到非 IDLE 状态直接报错

所以每次请求通过 Config 类（`AcademicConfig.createAcademicResearcherAgent()` / `CodeCraftsmanConfig.createCodeCraftsmanAgent()`）新建实例，请求结束后 `cleanup()` 清理。

### Q8：Agent 的取消机制怎么实现的？

**A**：双层机制——

1. **Reactor 层**：`Flux.doOnCancel()` → 当前端关闭 EventSource 时触发 → `agent.setCancelled(true)`
2. **Agent 层**：`volatile boolean cancelled`，ReAct 循环每步（think 前、think 后）都检查 `isCancelled()`，为 true 则 break 退出循环

volatile 保证多线程可见性——`doOnCancel` 在 subscriber 线程设置标志，ReAct 循环在 boundedElastic 线程读取标志，volatile 保证了跨线程可见。

---

## 三、SSE 流式输出

### Q9：为什么用 Flux + ServerSentEvent 而不是 SseEmitter？

**A**：三个原因——

1. **非阻塞**：SseEmitter 占用 Servlet 线程，Tomcat 默认 200 线程，50 个长连接 SSE 就占 1/4。Flux 在 Reactor 线程池运行，不占 Servlet 线程
2. **取消机制**：Flux 天然支持 `doOnCancel()`，前端关闭 EventSource 自动触发。SseEmitter 需要手动注册 `onTimeout` / `onCompletion` 回调
3. **ReAct 循环调度**：`Flux.create + Schedulers.boundedElastic().schedule()` 可以把阻塞的 LLM 调用调度到独立线程，sink.next() 事件能被逐条消费。SseEmitter 没有这种调度能力

### Q10：Flux.create 里为什么一定要用 Schedulers.boundedElastic()？

**A**：因为 ReAct 循环是**阻塞的**——`chatClient.prompt().call()` 是同步 HTTP 调用 DashScope API，一次调用可能等 5~30 秒。

如果直接在 `Flux.create(sink -> { ... })` 的 lambda 中执行 ReAct 循环：
- 整个循环在 subscriber 线程上阻塞执行
- `sink.next()` 的事件会**积压**，直到循环结束后 subscriber 线程才能消费
- 前端看到的是：等 30 秒 → 一次性收到所有事件，不是逐步推送

`Schedulers.boundedElastic().schedule()` 把 ReAct 循环调度到独立线程，subscriber 线程空闲，每条 `sink.next()` 事件都能立即被消费和推送到前端。

### Q11：SSE 事件为什么要分 thinking / tool_call / tool_result / answer / done 这么多类型？

**A**：区分展示用途——

| 事件类型 | 前端展示 | 是否落库 |
|---------|---------|---------|
| thinking | "正在分析问题..." 灰色提示 | ❌ |
| tool_call | "调用了 searchPapers" 工具标签 | ❌ |
| tool_result | 工具执行结果摘要（可展开看详情） | ❌ |
| step | "Step 3/15" 进度条 | ❌ |
| **answer** | **最终回答内容（绿色气泡）** | **✅ 唯一落库的事件** |
| done | 连接关闭信号 | ❌ |
| error | 红色错误提示 | ❌ |

中间过程（thinking/tool_call/tool_result）只推 SSE 不落库，减少数据库写入压力。只有 answer 类型落库到 `session_message` 表。

### Q12：ToolResultFormatter 是做什么的？为什么不直接把工具原始结果推给前端？

**A**：两个问题——

1. **可读性**：`searchPapers` 返回的原始数据是 `{"results":[{"title":"...","authors":[...],"abstract":"..."}]}` 这种 JSON，用户看不懂。Formatter 转为 `"📚检索论文｜命中 5 篇"` 这种中文摘要
2. **安全性**：`readFile` 返回的 filePath 是 `D:/workspace/user1/...` 绝对路径，直接推前端会泄露服务器目录结构。`sanitizeToolCallArgs()` 把 filePath 替换为纯文件名

设计为 content（摘要）+ detail（原始数据）双层：前端默认显示摘要，点击展开看完整数据。

---

## 四、RAG & 向量库

### Q13：为什么设计两套向量库而不是一套？

**A**：因为使用模式完全不同——

- **love_app_vectors**：全局共享知识库，启动时从 classpath `document/*.md` 加载恋爱相关文档，所有用户共用，不需要按用户/会话隔离
- **academic_vectors**：研究项目级知识库，每个用户每个研究项目的论文摘要不同，必须按 sessionId 隔离（`FilterExpressionBuilder.eq("sessionId", sessionId)`）

分表还能独立调参数：love_app 用 similarity 0.5 / top 3（恋爱场景宽容度高），academic 用 0.7 / top 5（学术要求精确匹配）。

### Q14：PDF 入库到向量库的完整流程？

**A**：5 步——

1. **上传**：`FileUploadController.uploadPdf()` → 文件存到 `{basePath}/{userId}/academic-researcher/papers/` → 返回相对路径
2. **解析**：`PdfParseSkill.parsePdfText(filePath)` → PDFBox 提取全文 → 5 步清洗（控制字符/换行/空行/trim/空格）→ 50K 截断
3. **切片**：`PdfVectorStoreSkill.storePdfToVector(text, sourceName, sessionId)` → `TokenTextSplitter(chunkSize=800, overlap=120)` 分段
4. **入库**：先 `deleteByPaperId` 幂等删除旧数据 → DashScope `text-embedding-v2` 生成 1536 维向量 → `PgVectorStore.add()` 写入 `academic_vectors` 表
5. **检索**：`KnowledgeBaseSearchTool.search(query, sessionId)` → `SearchRequest.builder().query().topK(5).similarityThreshold(0.7).filterExpression(sessionId=xxx)` → 余弦检索返回 top 5 文档

### Q15：学术向量库的会话隔离怎么实现？sessionId 过滤对性能有影响吗？

**A**：通过 Spring AI 的 `FilterExpressionBuilder`：

```java
FilterExpressionBuilder b = new FilterExpressionBuilder();
searchRequest = SearchRequest.builder()
    .query(query)
    .filterExpression(b.eq("sessionId", sessionId).build())
    .build();
```

PgVectorStore 在 SQL 层追加 `WHERE metadata->>'sessionId' = ?` 条件。

**性能影响**：`metadata` 是 JSONB 类型，`->>'sessionId'` 无法走 HNSW 索引，需要全表扫描过滤。当前数据量万级以下没问题（PgVector 先 HNSW 近似检索 top K，再在结果集上应用 filter），但数据量大时（10万+）可能需要把 sessionId 拆为独立列 + 复合索引。

### Q16：为什么用 DashScope text-embedding-v2 而不是 v3？

**A**：`text-embedding-v2` 输出 1536 维，`text-embedding-v3` 最高 1024 维。当前数据库表的向量列已经是 `vector(1536)`，换 v3 需要重建表和索引。而且 v2 对中文效果已经足够，v3 的主要优势是更灵活的维度配置和稍低的延迟，不值得为此做数据迁移。

---

## 五、多 Agent 协作

### Q17：多 Agent 协作的串行编排怎么实现的？

**A**：`AgentOrchestrator.collaborateAcademicThenCode()` 三步——

1. **学术阶段**：创建 AcademicResearcherAgent，执行 `runFlux()`，用 `StringBuilder` 收集 answer 事件内容。关键：`.filter(data -> !data.contains("\"type\":\"done\""))` 过滤掉学术阶段自己推的 done 事件——因为前端收到 done 会关闭 EventSource，后续代码工匠事件就全丢了
2. **handoff 事件**：在两阶段之间插入 `{"type":"handoff","agent_source":"code_craftsman"}`，前端据此展示"切换到代码工匠"
3. **代码阶段**：`Flux.defer(() -> { ... })` 延迟创建 CodeCraftsmanAgent，将用户原始问题 + 学术输出合并为 codePrompt。`Flux.concat(academicFlux, handoffFlux, codeFlux)` 串行拼接

### Q18：为什么要过滤学术阶段的 done 事件？不过滤会怎样？

**A**：前端 `ChatView.vue` 在收到任何 `type=done` 事件时会调用 `EventSource.close()` 关闭 SSE 连接。

不过滤的后果：
1. 学术研究员执行完 → 推送 done → 前端关闭 EventSource
2. 后续 handoff 事件 + 代码工匠全部事件 → 前端收不到 → 用户只看到学术输出

过滤后：
1. 学术研究员的 done 被过滤掉，前端不会关闭连接
2. handoff + 代码工匠事件正常推送
3. 最终代码工匠的 done 作为真正的结束信号

### Q19：AgentRouter 的意图分类准确率怎么样？有没有误分类的情况？

**A**：确实有。典型误分类场景——

- "帮我写一段 Python 排序代码" → 应该路由 code，但 LLM 可能因为"排序"联想到学术而分到 academic
- "什么是机器学习" → 应该 academic，但 LLM 可能分到 general

我的应对策略：
1. **Prompt 优先级**：system prompt 里明确"academic 优先于 code"（研究性问题优先走学术），"code 仅在明确要求写代码/调试时使用"
2. **code+academic 组合标签**：如果意图模糊（如"研究 GNN 并写代码"），路由返回 `code+academic`，走协作模式两个 Agent 都执行
3. **异常兜底**：路由失败（LLM 返回无法解析的标签）→ fallback 到 general → YuManusAgent 处理

---

## 六、安全

### Q20：文件安全隔离的三层防线具体怎么工作？

**A**：

1. **第一层：文件名校验**（FileUploadController/FileReadTool/FileWriteTool）
   - 文件名正则：`^[a-zA-Z0-9._-]+$`，只允许字母数字点横线下划线
   - 扩展名黑名单：`.env .key .pem .sh .bat .cmd .exe .dll`
   - 文件名黑名单：`id_rsa .gitcredentials .aws/credentials`

2. **第二层：路径穿越检测**（各 Tool 方法入口）
   - 检查路径中是否包含 `..`，包含直接拒绝
   - `Paths.get(baseDir, fileName).toAbsolutePath().normalize()` 规范化路径，消除符号链接等

3. **第三层：workspace 边界校验**（WorkspaceConfig.validatePathBelongsToUser）
   - `getUserWorkspacePath(userId, agentType)` 计算用户允许的目录基路径
   - 目标路径规范化后检查 `startsWith(allowedBase)`，不在则拒绝
   - 防止用户 A 通过构造路径访问用户 B 的文件

### Q21：JWT 认证为什么支持 `?token=` 查询参数？

**A**：因为 SSE 的 `EventSource` API **不支持自定义 Header**。

```javascript
// 前端代码 —— EventSource 无法设置 Authorization header
const eventSource = new EventSource('/api/router/chat/sse?message=xxx&token=xxx');
```

所以 `JwtAuthenticationFilter` 同时支持两种方式：
- `Authorization: Bearer <token>` — 普通 REST 请求
- `?token=<token>` 查询参数 — SSE EventSource 请求

安全性权衡：查询参数会出现在 URL 和服务器日志中，但 SSE 是只读流式连接，token 有效期 24 小时，泄露风险可控。生产环境应确保 HTTPS + 日志脱敏。

### Q22：CodeExecutionTool 的沙箱安全怎么做的？

**A**：双重防护——

1. **Docker 容器隔离**（docker.enabled=true 时）：
   ```bash
   docker run --cap-drop=ALL --read-only --network=none \
     --memory=256m --cpus=1 --pids-limit=64 \
     code-craftsman-sandbox:latest
   ```
   - `--cap-drop=ALL`：剥夺所有 Linux capabilities
   - `--read-only`：只读文件系统
   - `--network=none`：无网络访问
   - `--memory/--cpus`：资源限制

2. **静态代码分析**（SandboxSecurityPolicy）：
   - 扫描代码中的危险操作：`os.system / subprocess / socket / open(..., 'w') / import ctypes` 等
   - 按语言区分规则（Python/JS/Java/Go/Rust/C++）
   - 检测到危险操作 → 拒绝执行，返回安全策略错误

3. **ProcessBuilder 回退已禁用**：
   - `docker.enabled=false` 时不执行代码，直接返回"沙箱不可用"
   - 不会在宿主机上直接执行代码，防止 RCE

---

## 七、MCP & 外部集成

### Q23：MCP stdio 子进程是怎么工作的？

**A**：

```
Java 主进程
  └─ Spring AI MCP Client
       └─ 启动子进程：npx -y @amap/amap-maps-mcp-server@0.0.8
            └─ stdin/stdout JSON-RPC 2.0 通信
                 └─ amap-maps-mcp-server 调高德 HTTP API
                      └─ 返回结果
```

1. yml 配置 `command: npx.cmd`（Windows）/ `npx`（Linux），`args: [-y, @amap/amap-maps-mcp-server@0.0.8]`
2. Spring AI 启动时创建子进程，通过 `ToolCallbackProvider` 将 MCP 工具注册为 `ToolCallback[]`
3. 工具名自动加前缀：`amap-maps_weather`、`amap-maps_maps_regeocode` 等
4. Agent 调用工具 → `ToolCallingManager` 发送 JSON-RPC 请求到子进程 stdin → 子进程调高德 API → 结果写回 stdout → 返回 Agent

### Q24：为什么只有 YuManusAgent 加载高德地图工具？

**A**：工具隔离原则——

- 学术研究员：搜索论文、解析 PDF、生成报告，不需要地图
- 代码工匠：读写代码文件、执行代码、搜 StackOverflow，不需要地图
- 恋爱大师：纯对话，不调工具
- 通用助手（YuManusAgent）：什么都可能问，包括天气、地图、路线

`AgentOrchestrator.buildYuManusTools()` 中 `isAmapTool(toolName)` 按名前缀筛选 `amap*`，只把匹配的工具加入 YuManusAgent 的工具集。如果学术研究员也加载了地图工具，LLM 可能会误调——比如用户问"北京有什么大学"时，学术研究员可能调地图搜索而不是 searchPapers。

### Q25：MCP 不可用时应用怎么处理？

**A**：两层容错——

1. **Bean 层**：`ObjectProvider<ToolCallbackProvider>` 延迟注入，`getIfAvailable()` 返回 null 时不加载 MCP 工具，应用正常启动
2. **yml 开关**：`MCP_ENABLED=false` 可完全跳过 MCP 初始化

```java
// AgentOrchestrator.buildYuManusTools()
ToolCallbackProvider mcpProvider = mcpToolCallbackProviderProvider.getIfAvailable();
if (mcpProvider != null) {
    // 加载 amap 工具
} else {
    log.warn("MCP not available, continuing without map tools");
}
```

YuManusAgent 在没有地图工具时仍可用，只是无法回答天气/地图类问题。

---

## 八、部署 & 运维

### Q26：Docker 全容器化的好处？宿主机零依赖怎么做到的？

**A**：docker-compose.yml 三个容器——

1. **app 容器**：Eclipse Temurin JDK 17 基础镜像 + 项目 JAR，包含 Java 运行时
2. **web 容器**：Nginx 静态文件服务器，托管 Vue 前端构建产物
3. **mcp 容器**（可选）：Node.js 运行 MCP 服务

宿主机只需要 Docker + Docker Compose，不需要 JDK / Maven / Node / Nginx 任何运行时。构建在 CI 或本地完成（`mvn package` + `npm run build`），产物 COPY 进镜像。

好处：
- 环境一致性：开发、测试、生产同一镜像
- 快速回滚：`docker-compose down && docker-compose up -d` 即可
- 资源隔离：每个容器有独立的 CPU/内存限制

### Q27：密钥管理方案？Key 换了怎么办？

**A**：全部密钥通过环境变量注入，yml 用 `${ENV_VAR:默认值}` 引用：

```
DASHSCOPE_API_KEY    → DashScope LLM 调用
AMAP_MAPS_API_KEY    → 高德地图（传给 MCP 子进程）
JWT_SECRET           → JWT 签名密钥
DB_URL/DB_USERNAME/DB_PASSWORD → 数据库连接
ADMIN_USERNAME/ADMIN_PASSWORD → 管理员账号
```

换 Key 步骤：
1. 修改 `.env` 文件或 docker-compose.yml 的 environment
2. `docker-compose restart app`
3. 不需要改代码、不需要重新编译

### Q28：qwen-plus 模型下线了怎么办？

**A**：**零代码修改**。Spring Boot 环境变量优先级高于 yml，只需要：

```bash
# .env 或 docker-compose.yml
SPRING_AI_DASHSCOPE_CHAT_OPTIONS_MODEL=qwen-max
```

因为项目里 4 处 `model: qwen-plus` 都会被环境变量覆盖。如果新模型的 provider 也支持 Spring AI ChatModel 接口（如 qwen-max/qwen-turbo），连依赖都不用改。如果换到完全不同的 provider（如 OpenAI），才需要加依赖 + 改 ChatModel Bean。

---

## 九、问题排查 & 边界场景

### Q29：如果 Agent 执行到一半 LLM API 报错（400/429/500），怎么处理？

**A**：三层策略——

1. **Spring AI 内置重试**：`spring.ai.retry.max-attempts=2`，400/401/403 不重试
2. **ToolCallAgent.extractRecoveryContent()**：如果之前步骤已产出有效内容（AssistantMessage.text > 20 字符），从 messageList 倒序提取，优先输出已有内容而非只展示错误
3. **SecurityErrorSanitizer**：错误信息脱敏后再推送 SSE error 事件，不泄露内部堆栈

```java
// ToolCallAgent.thinkForStream() catch 块
} catch (Exception e) {
    String recoveryContent = extractRecoveryContent();
    if (StrUtil.isNotBlank(recoveryContent)) {
        getMessageList().add(new AssistantMessage(recoveryContent));
    } else {
        getMessageList().add(new AssistantMessage("处理时遇到了错误：" + sanitize(e.getMessage())));
    }
    return false;  // 不调工具，退出循环
}
```

### Q30：并发量大时 boundedElastic 线程池会不会打满？

**A**：`Schedulers.boundedElastic()` 默认上限 = 10 × CPU 核数，2 核服务器 = 20 线程。每个 SSE 连接占 1 个线程（ReAct 循环在 boundedElastic 上执行）。

20 个并发 SSE 长连接就会打满。缓解措施：
1. **RateLimitFilter**：每用户每分钟 30 次请求，防止连接数爆炸
2. **ReAct 循环有 maxSteps 限制**：学术研究员 15 步，代码工匠 10 步，不会无限占用线程
3. **SSE timeout**：yml `sse-timeout: 300000`（5 分钟），超时自动断开释放线程

**后续可优化**：配置自定义 `Schedulers.newBoundedElastic()` 增大上限，或改为 `Schedulers.parallel()` + 非阻塞 LLM 调用（`chatClient.stream()`）。

### Q31：向量库数据量大了怎么办？pgvector 的瓶颈在哪？

**A**：pgvector 的三个瓶颈——

1. **HNSW 索引构建**：INSERT 时需要计算向量距离更新索引，大批量写入很慢（当前每批 25 条就是为了避免超时）
2. **过滤 + 检索**：sessionId 过滤在 metadata JSONB 上做，无法走 HNSW 索引，数据量 >10 万后性能下降
3. **存储空间**：1536 维 float4 向量 = 6KB/条，10 万条 = 600MB，加索引 >1GB

当数据量 >100 万时的升级路径：
1. **短期**：sessionId 拆为独立列 + `(sessionId, embedding)` 复合索引
2. **中期**：拆到独立 RDS 实例，业务表和向量表 CPU 隔离
3. **长期**：迁移到 Milvus / Qdrant 等专用向量数据库，支持 IVF_PQ 量化和分布式

### Q32：学术研究员生成的 PDF 报告存在哪？用户怎么获取？

**A**：`ReportGeneratorTool.generateReport()` 用 iText 7 生成 PDF，存到：

```
{basePath}/{userId}/academic-researcher/reports/report_20260825_103000.pdf
```

用户获取方式：
1. 前端 SSE 收到 `tool_result` 事件，`content` 字段包含报告路径摘要，`detail` 字段包含完整 JSON（含 `filePath`）
2. 前端展示"报告已生成"卡片 + 下载按钮
3. 下载请求走 `FileReadTool` 或静态文件服务

**潜在问题**：当前 `FileUploadController` 只支持上传不支持下载，下载需要通过 Agent 工具读取文件内容或另开 HTTP 端点。生产环境应增加专门的文件下载 API。

---

## 十、设计取舍 & 开放性问题

### Q33：你觉得这个项目最大的技术挑战是什么？

**A**：**SSE 实时流式 + ReAct 阻塞循环的矛盾**。

ReAct 循环是同步阻塞的（LLM API 调用），但 SSE 要求事件逐步实时推送。如果不做线程调度，所有事件在循环结束后才一次性发出，失去了流式的意义。

解决过程：
1. 最初用 SseEmitter → 发现阻塞 Servlet 线程
2. 改用 Flux.create → 发现 ReAct 循环在 subscriber 线程执行，事件积压
3. 最终方案：`Flux.create + Schedulers.boundedElastic().schedule()`，ReAct 在独立线程，sink.next() 实时推送

### Q34：如果让你重新设计，会做哪些不同的选择？

**A**：

1. **BaseAgent.jsonEvent() 手动拼 JSON → Jackson ObjectMapper**：手动转义 `escapeJson()` 有边界 case 风险，Jackson 更可靠
2. **ToolResultFormatter switch-case → 策略模式**：每加一个 Tool 改 Formatter 违反 OCP，应改为每个 Tool 注册自己的 ResultFormatter
3. **nextStepPrompt 硬编码 → 外部配置文件**：systemPrompt 已经用 `prompts/` 目录管理，nextStepPrompt 应该同理
4. **answer 一次性推送 → token 级流式**：长回答（5000+ 字）等待时间长，应改为 `answer_chunk + answer_end` 逐 token 推送
5. **sessionId JSONB 过滤 → 独立列索引**：提前优化，避免数据量大了再改表结构

### Q35：你对 AI Agent 应用开发有什么理解？和传统 Web 开发有什么本质区别？

**A**：三个本质区别——

1. **非确定性**：传统 Web 请求的 Controller → Service → DAO 链路是确定性的，输入相同输出一定相同。Agent 的 LLM 调用是非确定性的——同一个问题可能走不同的工具链路，甚至同一个工具不同调用返回不同结果。**设计重点从"确保正确路径"转向"兜底所有异常路径"**。

2. **延迟分布不同**：传统 Web 请求 P99 < 1s。Agent 一次 ReAct 循环可能 30~60 秒（3~5 步 LLM 调用），必须用 SSE 流式输出让用户感知进度，否则用户以为系统卡死了。

3. **状态管理更复杂**：传统 Web 无状态（每个请求独立）。Agent 的 messageList 是有状态的（历史对话决定下一步行为），而且状态不可序列化（LLM 上下文窗口有限，不能无限累积）。需要设计窗口裁剪、摘要压缩、持久化恢复等机制。

核心认知：**AI 应用不是"加了个 LLM API"的传统应用，而是一种新的编程范式——用 prompt 编程而非用代码编程，用引导而非用控制流**。
