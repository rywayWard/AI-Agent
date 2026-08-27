# 功能深度拆解文档

> 逐功能拆解：核心代码路径、关键方法、入参/返回值、内部逻辑逐步分解、Spring-AI 机制

---

## 1. AgentRouter 智能路由分发逻辑

### 核心代码
`src/main/java/com/ry/ryaiagent/agent/router/AgentRouter.java`

### 关键方法

| 方法 | 入参 | 返回值 | 说明 |
|------|------|--------|------|
| `route(String userInput)` | 用户输入文本 | 路由标签：`code` / `academic` / `love` / `code+academic` / `general` | 根据意图识别路由目标 |

### 内部执行逻辑逐步拆解

```
① 开关检查：app.router.enabled=false → 直接返回 "general"
② 空值检查：userInput 为 null 或空 → 返回 "general"
③ 截取输入：userInput 超 200 字 → 截取前 200 字 + "..."
④ 构造 ChatClient：
   ChatClient.builder(dashscopeChatModel).build()
   .prompt()
   .system(ROUTER_PROMPT)     ← 60 行硬编码 system prompt，定义 5 个分类规则
   .user(truncatedInput)      ← 用户问题
   .call()                    ← 同步调用 DashScope
   .content()                 ← 获取纯文本输出
⑤ 清理 LLM 输出：
   tag = result.trim().toLowerCase()
⑥ 标签提取（优先级从高到低）：
   - 包含 "code+academic" 或同时含 code+academic → "code+academic"
   - 包含 "academic" → "academic"（★ 优先于 code，防止"生成PDF报告"误判）
   - 包含 "love" → "love"
   - 包含 "code" → "code"
   - 等于 "general" → "general"
   - 其他 → 兜底 "general" + warn 日志
⑦ 异常兜底：catch → 返回 "general"
```

### 使用的 Spring-AI 机制

| 机制 | 用法 |
|------|------|
| **ChatClient** | `ChatClient.builder(chatModel).build()` — 最简同步调用 |
| **Prompt (system/user)** | `.system(ROUTER_PROMPT).user(truncatedInput)` — system prompt 定义分类规则 |
| **ChatModel (DashScope)** | 构造函数注入 `dashscopeChatModel`，由 Spring AI 自动配置 |
| **@Value** | `@Value("${app.router.model:qwen-plus}")` — 路由专用模型可配置 |

**关键设计**：路由调用是**同步阻塞**的（`.call()`），不是流式。因为路由结果必须先拿到，才能决定后续走哪个 Agent。

---

## 2. 自定义 Skill：PdfParseSkill & ReferenceFormatSkill

### 2.1 PdfParseSkill

#### 核心代码
`src/main/java/com/ry/ryaiagent/skill/PdfParseSkill.java`

#### 关键方法

| 方法 | 入参 | 返回值 | 说明 |
|------|------|--------|------|
| `parsePdfText(String filePath)` | PDF 文件路径（绝对或相对） | 格式化文本字符串：`PDF parsed successfully.\nFile: xxx\nPages: N\nCharacters: M\n---\n{cleanedText}` | PDFBox 解析 + 清洗 + 截断 |

#### 内部执行逻辑逐步拆解

```
① 基本校验：
   - filePath 为 null/blank → Error
   - 包含 ".." → Error: Path traversal not allowed
   - 不以 .pdf 结尾 → Error: Only PDF files supported

② 路径解析 + 安全校验（双分支）：
   - 绝对路径 → Paths.get(trimmed).toAbsolutePath().normalize() → validateInWorkspace()
   - 相对路径 → 基于 workspaceConfig.getUserWorkspacePath("default","academic-researcher") 解析
     → 再 validateInWorkspace()
   validateInWorkspace()：resolvedPath 必须以 workspaceConfig.getBasePath() 开头

③ 文件存在性校验：
   - !exists → Error: File not found
   - !isFile → Error: Not a regular file
   - length > 50MB → Error: File too large

④ PDFBox 解析：
   Loader.loadPDF(pdfFile)  → PDDocument
   PDFTextStripper.setSortByPosition(true)  → rawText

⑤ 文本清洗 cleanText()：
   a. 去除控制字符（保留 \n \t \r 和 >= 0x20 的字符）
   b. 统一换行：\r\n → \n, \r → \n
   c. 合并空行：3+ 连续换行 → 2 换行（1 个空行）
   d. 每行 trim + 行内连续空格合并
   e. 整体 trim

⑥ 截断保护：cleanedText 超 50000 字符 → 截断 + 添加 Truncated 标记

⑦ 构建结果字符串并返回
```

#### 使用的 Spring-AI 机制

| 机制 | 用法 |
|------|------|
| **@Tool** | `@Tool(description = "Extract plain text from a PDF file...")` — 注册为 Agent 可调用的工具 |
| **@ToolParam** | `@ToolParam(description = "Absolute or relative path...")` — 参数描述，LLM 据此理解如何传参 |
| **@Component** | Spring Bean 注册，被 AcademicConfig 通过 `ToolCallbacks.from()` 转为 ToolCallback |

**设计要点**：PdfParseSkill 是纯文本提取（非结构化解析），输出清洗后的纯文本，供下游 PdfVectorStoreSkill 切片入库。

---

### 2.2 ReferenceFormatSkill

#### 核心代码
`src/main/java/com/ry/ryaiagent/skill/ReferenceFormatSkill.java`

#### 关键方法

| 方法 | 入参 | 返回值 | 说明 |
|------|------|--------|------|
| `formatArxivReference(String arxivId)` | arXiv 论文 ID（如 `2302.05922`） | GB/T 7714 格式参考文献字符串 | 调 arXiv API → 格式化输出 |

#### 返回值示例
```
BROWN T, MANN B. Language Models are Few-Shot Learners[EB/OL]. arXiv preprint arXiv:2005.14165, 2020. https://arxiv.org/abs/2005.14165
```

#### 内部执行逻辑逐步拆解

```
① 清洗 arxivId — sanitizeArxivId()：
   - 去除前缀：arxiv: / arXiv: / https://arxiv.org/abs/
   - 去除版本号：v1 / v2
   - 格式校验：新格式 \d{4}.\d{4,6} 或旧格式 category/NNNNNNN
   - 无效 → 返回 null → Error

② 调用 arXiv API：
   URL = "https://export.arxiv.org/api/query?id_list=" + URLEncoder.encode(cleanId)
   HttpUtil.createGet(url).setMaxRedirectCount(3).timeout(30000).execute().body()
   ← 必须启用重定向（arXiv HTTP→HTTPS 301），timeout 30s

③ XML 解析（手动字符串 split，不用 XML parser）：
   - 按 "<entry>" split，取 entries[1]
   - extractXmlTag(entry, "title") → 标题
   - 按 "<author>" split → 逐个 extractXmlTag(part, "name") → 作者列表
   - extractXmlTag(entry, "published") → 取前 4 字符 → 年份
   - extractXmlTag(entry, "id") → 论文 URL

④ 格式化 GB/T 7714 — formatGBT7714()：
   - 作者格式化：英文名 → 姓全大写 + 名首字母缩写（如 "Tom Brown" → "BROWN T"）
   - 3 人以上 → 前 3 人 + "et al"
   - 中文名直接保留
   - 拼装：作者. 标题[EB/OL]. arXiv preprint arXiv:ID, 年份. URL
```

#### 使用的 Spring-AI 机制

| 机制 | 用法 |
|------|------|
| **@Tool** | `@Tool(description = "Format an arXiv paper reference in GB/T 7714...")` |
| **@ToolParam** | `@ToolParam(description = "arXiv paper ID...")` |
| **@Component** | Spring Bean，被 AcademicConfig 转为 ToolCallback |

**设计要点**：不依赖任何 XML 解析库，纯字符串 split + indexOf 提取标签内容。arXiv API 返回 Atom XML 格式，结构简单稳定。

---

## 3. PGVector 向量知识库检索 searchKnowledgeBase

### 核心代码

| 文件 | 路径 |
|------|------|
| KnowledgeBaseSearchTool | `src/main/java/com/ry/ryaiagent/tool/research/KnowledgeBaseSearchTool.java` |
| AcademicKnowledgeBase | `src/main/java/com/ry/ryaiagent/rag/AcademicKnowledgeBase.java` |
| AcademicVectorStoreConfig | `src/main/java/com/ry/ryaiagent/rag/AcademicVectorStoreConfig.java` |

### 关键方法

| 方法 | 入参 | 返回值 | 说明 |
|------|------|--------|------|
| `KnowledgeBaseSearchTool.searchKnowledgeBase()` | query, sessionId(可选), topK(默认5), similarityThreshold(默认0.7) | JSON `{"documents":[...], "totalFound":N, "query":"..."}` | 对外暴露给 Agent |
| `AcademicKnowledgeBase.search()` | query, topK, similarityThreshold, sessionId(可选) | `List<Map<String, Object>>` (content, metadata, score) | 内部 PGVector 检索 |

### 内部执行逻辑逐步拆解

```
KnowledgeBaseSearchTool.searchKnowledgeBase():
① 参数归一化：
   - topK: null 或超范围 → defaultTopK（由 AcademicConfig 传入，默认 5，最大 20）
   - similarityThreshold: null 或超范围 → defaultSimilarityThreshold（默认 0.7）

② 委托 AcademicKnowledgeBase.search()：
   a. 构建 SearchRequest：
      SearchRequest.builder()
        .query(query)                      ← 查询文本
        .topK(topK)                        ← 返回最相关 K 个
        .similarityThreshold(threshold)    ← 余弦相似度阈值
   b. sessionId 过滤（会话隔离）：
      if sessionId 非空：
        FilterExpressionBuilder filter = new FilterExpressionBuilder();
        filter.eq("sessionId", sessionId.trim()).build()
        → requestBuilder.filterExpression(filter)
      效果：SQL WHERE metadata->>'sessionId' = 'xxx'

③ 调用 PgVectorStore.similaritySearch(searchRequest)：
   - Spring AI 自动：query → DashScope text-embedding-v2 → 1536 维向量
   - PGVector 执行：SELECT * FROM academic_vectors ORDER BY embedding <=> query_vector LIMIT topK
   - 过滤：similarity > threshold + sessionId filter
   - 返回 List<Document>

④ 结果转换：
   每个 Document → Map{"content": text, "metadata": {...}, "score": distance}
   score 取自 metadata.getOrDefault("distance", 0.0)

⑤ 空结果建议：
   if results.isEmpty() → response.put("suggestion", "No relevant documents... Consider using searchPapers...")

⑥ JSON 序列化返回（Hutool JSONUtil）
```

### 向量库表结构

```sql
-- academic_vectors (PgVectorStore 自动创建)
CREATE TABLE academic_vectors (
    id          UUID PRIMARY KEY,           -- Spring AI 自动生成
    content     TEXT,                        -- 文档片段文本
    metadata    JSONB,                       -- 元数据 (paperId, sessionId, sourceName, chunkIndex, ...)
    embedding   vector(1536)                 -- DashScope text-embedding-v2 向量
);
```

### 使用的 Spring-AI 机制

| 机制 | 用法 |
|------|------|
| **@Tool + @ToolParam** | KnowledgeBaseSearchTool 注册为 Agent 工具 |
| **VectorStore (PgVectorStore)** | `academicVectorStore.similaritySearch(SearchRequest)` — PGVector 余弦检索 |
| **SearchRequest** | `.query().topK().similarityThreshold().filterExpression()` — 构建检索请求 |
| **FilterExpressionBuilder** | `filter.eq("sessionId", value)` — 元数据字段过滤（PGVector JSONB metadata 查询） |
| **EmbeddingModel** | DashScope text-embedding-v2，Spring AI 自动将 query 文本转 1536 维向量 |
| **Document** | Spring AI 统一文档模型：`Document(text, metadata)` |

**关键设计**：sessionId 过滤实现会话级知识库隔离——不同用户/会话的 PDF 上传数据互不可见。

---

## 4. PDF 上传文件安全校验 & 路径隔离 & 用户 Workspace 隔离

### 核心代码

| 文件 | 路径 | 职责 |
|------|------|------|
| FileUploadController | `controller/FileUploadController.java` | PDF 上传入口 |
| WorkspaceConfig | `config/WorkspaceConfig.java` | 多用户目录管理 + 安全校验 |
| FileReadTool | `tool/FileReadTool.java` | 代码工匠文件读取 |
| FileWriteTool | `tool/FileWriteTool.java` | 代码工匠文件写入 |
| PdfParseSkill | `skill/PdfParseSkill.java` | PDF 解析路径校验 |
| PdfVectorStoreSkill | `skill/PdfVectorStoreSkill.java` | PDF 向量入库 |

### 4.1 FileUploadController — PDF 上传安全校验

#### 关键方法

| 方法 | 入参 | 返回值 |
|------|------|--------|
| `uploadPdf(MultipartFile file, String userId)` | PDF 文件 + 用户ID | `Map{"success":true/false, "filePath":"uploads/xxx.pdf", "errorCode":"..."}` |

#### 内部逻辑

```
① 空文件校验：file.isEmpty() → FILE_EMPTY
② 大小校验：file.getSize() > 50MB → FILE_TOO_LARGE
③ 文件名安全校验：
   - null/blank → INVALID_FILENAME
   - 包含 ".." 或 "/" 或 "\\" → INVALID_FILENAME（路径穿越防护）
   - baseName 不匹配 SAFE_FILENAME_PATTERN（^[\\u4e00-\\u9fa5a-zA-Z0-9_.\\-]+$）→ INVALID_FILENAME
④ 类型校验：不以 .pdf 结尾 → NOT_PDF
⑤ 写入 workspace：
   - workspace = getUserWorkspacePath(userId, "academic-researcher") + "/uploads"
   - Files.createDirectories(workspace)
   - 防冲突文件名：System.currentTimeMillis() + "_" + fileName
   - 二次校验：dest.toAbsolutePath().normalize().startsWith(workspace)
   - file.transferTo(dest)
⑥ 返回：relativePath = "uploads/" + safeFileName（不暴露服务器绝对路径！）
```

### 4.2 WorkspaceConfig — 多用户目录隔离

#### 关键方法

| 方法 | 入参 | 返回值 | 说明 |
|------|------|--------|------|
| `getUserWorkspacePath(userId, agentType)` | userId(可null), agentType | 绝对路径 | `{basePath}/{userId}/{agentType}` |
| `validatePathBelongsToUser(targetPath, userId, agentType)` | 绝对路径, userId, agentType | null=安全, 非null=错误信息 | 路径越权检测 |
| `sanitizeUserId(userId)` | 原始 userId | 清洗后 userId | 去穿越字符 + fallback |

#### 路径模板

```
basePath = ${app.workspace.base-path}  (默认 System.getProperty("user.dir") + "/workspace")

用户目录结构：
  {basePath}/{userId}/code-craftsman/...
  {basePath}/{userId}/academic-researcher/uploads/      ← PDF 上传
  {basePath}/{userId}/academic-researcher/papers/       ← 论文文件
  {basePath}/{userId}/academic-researcher/reports/      ← 生成报告
```

#### sanitizeUserId 逻辑
```
null/blank → "default"
trim → 去除前后空格
包含 ".." 或 "/" 或 "\\" → fallback "default" + warn 日志
长度 > 64 → 截断到 64
```

### 4.3 FileReadTool / FileWriteTool — 代码工匠文件操作

#### 安全校验三层防线

```
第 1 层：validatePath()
  - 包含 ".." 或 "~" → Path traversal not allowed
  - 绝对路径 → Absolute paths not allowed
  - 扩展名黑名单：
    读：.env, .key, .pem, .p12, .pfx, .jks, .keystore, .secret
    写：.env, .key, .pem, .p12, .sh, .bat, .cmd, .ps1, .exe, .dll
  - 文件名黑名单（读）：.env, .gitcredentials, .npmrc, .pypirc, id_rsa, id_ed25519...

第 2 层：resolveAndValidate()
  - Paths.get(workspaceDir, filePath).toAbsolutePath().normalize()
  - !resolved.startsWith(workspaceDir) → null（路径穿越检测）

第 3 层：workspaceConfig.validatePathBelongsToUser()
  - 解析后路径必须以 getUserWorkspacePath(userId, agentType) 开头
  - 跨用户访问 → Access denied
```

### 使用的 Spring-AI 机制

| 机制 | 用法 |
|------|------|
| **@Tool + @ToolParam** | FileReadTool.readFile / FileWriteTool.writeFile 注册为代码工匠工具 |
| **@ConfigurationProperties** | WorkspaceConfig 通过 `@ConfigurationProperties(prefix = "app.workspace")` 绑定 yml 配置 |

**关键设计**：所有文件工具强制使用**相对路径**（相对于用户 workspace），绝对路径直接拒绝。文件名黑名单防止密钥/脚本文件泄露。

---

## 5. SSE 流式输出给前端的实现

### 核心代码

| 文件 | 路径 | 职责 |
|------|------|------|
| BaseAgent | `agent/BaseAgent.java` | SSE 事件类型定义 + jsonEvent 构建 + emitSinkEvent |
| ToolCallAgent | `agent/ToolCallAgent.java` | thinkForStream / actForStream 推送事件 |
| YuManusAgent | `agent/YuManusAgent.java` | Flux.create + Schedulers.boundedElastic() 典型模板 |
| RouterAgentController | `controller/RouterAgentController.java` | Flux→ServerSentEvent 转换 + doOnComplete 落库 |

### SSE 事件类型定义

| 事件类型 | 常量 | 推送时机 | content 内容 | 是否落库 |
|----------|------|----------|-------------|---------|
| `thinking` | EVENT_THINKING | thinkForStream 开始 | "正在分析问题..." | ❌ |
| `tool_call` | EVENT_TOOL_CALL | LLM 返回工具调用 | "Tool: xxx, Args: {...}" | ❌ |
| `tool_result` | EVENT_TOOL_RESULT | 工具执行完毕 | 用户可读摘要 + detail 原始数据 | ❌ |
| `step` | EVENT_STEP | 每步开始 | "Step 1/10" | ❌ |
| `answer` | EVENT_ANSWER | ReAct 循环结束 | 最终完整回答 | ✅ |
| `done` | EVENT_DONE | 流结束 | "Task completed" | ❌ |
| `error` | EVENT_ERROR | 异常 | 错误信息 | ❌ |
| `meta` | — | 路由分发后首个事件 | `{"source":"code","label":"代码工匠"}` | ❌ |
| `handoff` | — | 多 Agent 协作阶段切换 | `{"agent_source":"code_craftsman",...}` | ❌ |

### SSE 事件 JSON 格式

```json
{
  "type": "tool_call",
  "content": "Tool: readFile, Args: {\"filePath\":\"src/main/java/Service.java\"}",
  "step": 2,
  "timestamp": "2026-08-25 15:30:00",
  "toolName": "readFile"
}
```

tool_result 增加可选 `detail` 字段（原始完整数据，前端折叠展示）。

### 内部执行逻辑（以 YuManusAgent 为典型模板）

```
runFlux(userPrompt) 实现：

① Flux.create(sink -> {
    // 在 sink 回调内部完成所有逻辑

② 基础校验：
   state != IDLE → sink.next(error事件) + sink.complete()
   prompt 为空 → 同上

③ 初始化状态：
   setState(RUNNING)
   messageList.add(new UserMessage(userPrompt))

④ ★ 关键：Schedulers.boundedElastic().schedule(() -> {
    // 将阻塞的 ReAct 循环调度到独立线程
    // 这样 subscriber 线程空闲，能逐条消费 sink.next() 事件

⑤ ReAct 循环（for i = 0 to maxSteps）：
   a. 检查 cancelled 标志（volatile）→ break
   b. emitSinkEvent(sink, EVENT_STEP, "Step N/M", stepNumber)
   c. shouldAct = thinkForStream(sink, stepNumber)
      → 内部：
         - messageList.add(new UserMessage(nextStepPrompt))
         - emitSinkEvent(sink, EVENT_THINKING, "正在分析问题...")
         - chatClient.prompt(prompt).system(systemPrompt).toolCallbacks(tools).call()
         - 遍历 toolCallList → emitSinkEvent(sink, EVENT_TOOL_CALL, toolCallInfo)
         - 无工具 → messageList.add(assistantMessage), return false
   d. !shouldAct → break
   e. actForStream(sink, stepNumber)
      → 内部：
         - toolCallingManager.executeToolCalls(prompt, toolCallChatResponse)
         - 遍历 toolResponseMessage.getResponses()
           → ToolResultFormatter.formatSummary(name, rawResult) → content
           → emitSinkEvent(sink, EVENT_TOOL_RESULT, summary, step, name, rawResult)
         - terminateToolCalled → setState(FINISHED)

⑥ 循环结束：
   - getFinalAnswer() → 从 messageList 倒序找最后一条 AssistantMessage.text
   - emitSinkEvent(sink, EVENT_ANSWER, finalAnswer, currentStep)
   - emitSinkEvent(sink, EVENT_DONE, "Task completed", currentStep)

⑦ finally:
   cleanup()
   sink.complete()   ← 关闭 Flux 流，前端 EventSource 收到后断开

})  // end Schedulers.boundedElastic().schedule()
})  // end Flux.create
```

### Controller 层 SSE 包装

```java
// RouterAgentController.routeToCodeCraftsman() 典型代码：
return agent.runFlux(message)
    .doOnNext(data -> {
        // 解析 answer 事件，收集完整回答
        if (data.contains("\"type\":\"answer\"")) {
            fullResponse.append(node.get("content").asText());
        }
    })
    .doOnComplete(() -> {
        // answer 落库
        sessionService.saveMessage(sessionId, "code_craftsman", "assistant",
            fullResponse.toString(), "answer", lastStep.get());
    })
    .doOnCancel(() -> {
        agent.setCancelled(true);  // 通知 Agent 停止 ReAct 循环
    })
    .map(data -> ServerSentEvent.<String>builder()
        .event("message")     ← SSE event 字段
        .data(data)           ← SSE data 字段（JSON 字符串）
        .build());
```

### 使用的 Spring-AI 机制

| 机制 | 用法 |
|------|------|
| **ChatClient (.call())** | thinkForStream 中同步调用 LLM（阻塞等结果再推送事件） |
| **ToolCallingManager** | actForStream 中手动执行工具（非 Spring AI 内置自动执行） |
| **DashScopeChatOptions.internalToolExecutionEnabled=false** | 禁用 Spring AI 自动工具执行，由代码控制 think/act 分离 |
| **Prompt + Message** | 构造 LLM 输入：`new Prompt(messageList, chatOptions)` |
| **Reactor Flux** | `Flux.create(sink -> {...})` — SSE 事件流 |
| **FluxSink** | `sink.next(jsonEvent)` — 逐条推送事件 |
| **Schedulers.boundedElastic()** | 将阻塞 ReAct 循环调度到独立线程 |
| **ServerSentEvent** | Spring WebFlux SSE 封装：`.event("message").data(json)` |

**关键设计**：
1. `internalToolExecutionEnabled=false` → Spring AI 不自动执行工具，由 `ToolCallingManager.executeToolCalls()` 手动触发，这样可以在执行前后精确推送 tool_call / tool_result 事件
2. `Schedulers.boundedElastic()` → 避免 subscriber 线程被 ReAct 循环阻塞，确保 `sink.next()` 事件能逐条实时推送到前端
3. `cancelled` volatile 标志 → 前端关闭 EventSource 时 `doOnCancel` 设置取消，ReAct 循环在每步检查后 break

---

## 6. 多智能体 nextStepPrompt 驱动循环执行机制

### 核心代码

| 文件 | 路径 | 职责 |
|------|------|------|
| BaseAgent | `agent/BaseAgent.java` | `nextStepPrompt` 属性定义 |
| ToolCallAgent | `agent/ToolCallAgent.java` | `thinkForStream()` 中注入 nextStepPrompt |
| AcademicResearcherAgent | `agent/academic/AcademicResearcherAgent.java` | 学术研究员 nextStepPrompt |
| CodeCraftsmanAgent | `agent/code/CodeCraftsmanAgent.java` | 代码工匠 nextStepPrompt |
| YuManusAgent | `agent/YuManusAgent.java` | 通用助手 nextStepPrompt |

### 机制解析

**nextStepPrompt** 是每次 ReAct 循环 `think()` 阶段自动注入的 UserMessage，作用是引导 LLM 在每一步做决策：该调什么工具、还是直接回答。

#### 注入位置（ToolCallAgent.thinkForStream）

```java
// 第 1 步：如果有 nextStepPrompt，作为 UserMessage 加入 messageList
if (StrUtil.isNotBlank(getNextStepPrompt())) {
    UserMessage userMessage = new UserMessage(getNextStepPrompt());
    getMessageList().add(userMessage);
}

// 第 2 步：将整个 messageList（包含历史 + system + nextStep + 工具结果）发给 LLM
Prompt prompt = new Prompt(messageList, this.chatOptions);
ChatResponse chatResponse = getChatClient().prompt(prompt)
    .system(getSystemPrompt())
    .toolCallbacks(availableTools)
    .call()
    .chatResponse();
```

#### 三个 Agent 的 nextStepPrompt 对比

| Agent | nextStepPrompt 核心内容 | 设计意图 |
|-------|------------------------|---------|
| **AcademicResearcherAgent** | 列出 9 个工具选项 + 使用场景：<br>1. searchKnowledgeBase（先查本地）<br>2. searchPapers（本地不够→外部搜索）<br>3. parsePDF / parsePdfText<br>4. storePdfToVector（解析后入库）<br>5. generateReport（生成 PDF 报告）<br>6. formatArxivReference（参考文献格式化）<br>7. JSON/Markdown 直接输出<br>8. doTerminate（任务完成）<br>+ "Never announce without executing" | 引导学术研究员按固定工具链路执行，防止跳步 |
| **CodeCraftsmanAgent** | 6 条决策规则：<br>1. readFile / 2. writeFile / 3. executeCode / 4. searchStackOverflow / 5. doTerminate<br>+ **CRITICAL RULES**: ALWAYS call a tool, NEVER just describe | 强制每步必须调工具，禁止"只说不做" |
| **YuManusAgent** | 3 句话：提供回答 → doTerminate 结束 → 不要调用没有的工具 | 简洁引导，通用场景不强调工具链 |

#### 循环执行流程图

```
┌─────────────────────────────────────────────┐
│           ReAct Loop (maxSteps 次)           │
│                                              │
│  Step N:                                     │
│  ┌──────────────────────────────────────┐   │
│  │ thinkForStream(sink, stepNumber):    │   │
│  │                                      │   │
│  │  messageList += UserMessage(         │   │
│  │    nextStepPrompt)    ← 每步注入！    │   │
│  │                                      │   │
│  │  → push "thinking" SSE event         │   │
│  │                                      │   │
│  │  LLM 输入 = [                        │   │
│  │    SystemPrompt,                     │   │
│  │    历史消息(user/assistant/tool),     │   │
│  │    nextStepPrompt  ← 引导决策         │   │
│  │  ]                                   │   │
│  │                                      │   │
│  │  LLM 输出：                          │   │
│  │  - 有 ToolCall → push "tool_call"    │   │
│  │    → return true (shouldAct)         │   │
│  │  - 无 ToolCall → 记录 assistantMsg   │   │
│  │    → return false (结束循环)          │   │
│  └──────────────┬───────────────────────┘   │
│                 │                            │
│          shouldAct=true                      │
│                 ▼                            │
│  ┌──────────────────────────────────────┐   │
│  │ actForStream(sink, stepNumber):      │   │
│  │                                      │   │
│  │  toolCallingManager.executeToolCalls │   │
│  │  → ToolResponseMessage 加入 messageList│   │
│  │  → push "tool_result" SSE event      │   │
│  │  → if doTerminate: setState(FINISHED) │   │
│  └──────────────┬───────────────────────┘   │
│                 │                            │
│          继续下一步 / FINISHED               │
└─────────────────────────────────────────────┘
```

**关键设计**：
1. nextStepPrompt **每次循环都注入**，不是只注入一次 — 这确保 LLM 每步都被引导
2. LLM 看到 messageList 里**累积的所有历史**（包括之前工具的返回结果），能基于上下文做决策
3. `internalToolExecutionEnabled=false` — LLM 只输出工具调用意图，不自动执行，由 actForStream 手动触发
4. LLM 不输出 ToolCall 时（直接文本回复）→ `shouldAct=false` → 跳出循环 → push answer

### 使用的 Spring-AI 机制

| 机制 | 用法 |
|------|------|
| **Prompt (UserMessage)** | nextStepPrompt 作为 UserMessage 注入，引导 LLM 决策 |
| **ChatClient.prompt()** | `.prompt(prompt).system(systemPrompt).toolCallbacks(tools).call()` |
| **ToolCallbacks** | `.toolCallbacks(availableTools)` — 告知 LLM 当前有哪些工具可用 |
| **AssistantMessage.ToolCall** | `assistantMessage.getToolCalls()` — 解析 LLM 输出的工具调用意图 |
| **ToolCallingManager** | `toolCallingManager.executeToolCalls(prompt, chatResponse)` — 手动执行工具 |
| **ToolExecutionResult** | `.conversationHistory()` — 执行后更新的消息列表（含 ToolResponseMessage） |

---

## 7. MCP stdio 子进程调用高德地图天气服务

### 核心代码

| 文件 | 路径 | 职责 |
|------|------|------|
| application.yml | `src/main/resources/application.yml` | MCP stdio 连接配置 |
| AgentOrchestrator | `agent/router/AgentOrchestrator.java` | buildYuManusTools() 加载 MCP 工具 |
| YuManusAgent | `agent/YuManusAgent.java` | 唯一使用 MCP 工具的 Agent |

### application.yml MCP 配置

```yaml
spring:
  ai:
    mcp:
      client:
        enabled: ${MCP_ENABLED:true}           # 总开关
        request-timeout: ${MCP_REQUEST_TIMEOUT:60s}
        stdio:
          connections:
            amap-maps:                          # 连接名
              command: ${MCP_NPX_CMD:npx.cmd}  # Windows=npx.cmd, Linux=npx
              args:
                - -y                            # npx 自动确认
                - "@amap/amap-maps-mcp-server@0.0.8"  # ★ 必须用 0.0.8
              env:
                AMAP_MAPS_API_KEY: ${AMAP_MAPS_API_KEY:}
```

### 内部执行逻辑逐步拆解

```
① Spring AI MCP Client 启动阶段：
   - 读取 yml 配置
   - 启动子进程：npx -y @amap/amap-maps-mcp-server@0.0.8
     等价于执行 shell 命令：npx.cmd -y "@amap/amap-maps-mcp-server@0.0.8"
   - 子进程环境变量注入：AMAP_MAPS_API_KEY=2698c7ee...
   - 通过 stdin/stdout 建立 JSON-RPC 2.0 通信通道
   - 子进程初始化完成后，Spring AI 通过 JSON-RPC 获取工具列表
   - 工具名格式：amap-maps_weather / amap-maps_maps_geo / amap-maps_maps_search_detail 等
   - 包装为 ToolCallback[]，注册到 Bean "mcpToolCallbackProvider"

② AgentOrchestrator.buildYuManusTools()：
   - ToolCallbackProvider mcpProvider = mcpToolCallbackProviderProvider.getIfAvailable()
   - if mcpProvider != null:
     mcpTools = mcpProvider.getToolCallbacks()
     for each tool:
       if isAmapTool(tool.name()) → tools.add(tool)
   - isAmapTool 判断：toolName.toLowerCase().startsWith("amap") ||
                      toolName.contains("amap-maps") || toolName.contains("amap_maps")
   - ★ 只有 YuManusAgent 加载高德工具，其他 Agent 严格隔离

③ YuManusAgent 执行工具调用时（actForStream）：
   - toolCallingManager.executeToolCalls(prompt, toolCallChatResponse)
   - Spring AI 识别到工具名为 amap-maps_xxx
   - 路由到 MCP Client 的 ToolCallback
   - MCP Client 通过 stdin 发送 JSON-RPC 请求：
     {"jsonrpc":"2.0","method":"tools/call","params":{"name":"amap-maps_weather","arguments":{"city":"北京"}}}
   - amap-maps-mcp-server 子进程收到请求
   - 子进程内部调用高德地图 Web API：
     https://restapi.amap.com/v3/weather/weatherInfo?city=北京&key=2698c7ee...
   - 子进程将高德 API 响应通过 stdout 返回（JSON-RPC response）
   - Spring AI MCP Client 解析 JSON-RPC response → ToolResponseMessage
   - actForStream 推送 tool_result SSE 事件

④ 工具结果返回给 LLM：
   - ToolResponseMessage 加入 messageList
   - 下一次 thinkForStream 时，LLM 看到工具返回的数据
   - LLM 综合后输出 answer
```

### 子进程通信架构图

```
┌─────────────────────────────────────────────────┐
│                   JVM (Spring Boot)              │
│                                                  │
│  YuManusAgent                                    │
│       │                                          │
│       ▼                                          │
│  ToolCallingManager                              │
│       │                                          │
│       ▼                                          │
│  Spring AI MCP Client                            │
│       │  stdin  ──JSON-RPC──▶  ┌──────────────┐ │
│       │                        │ npx 子进程     │ │
│       │  stdout ◀─JSON-RPC──  │ amap-maps-    │ │
│       │                        │ mcp-server    │ │
│       │                        └──────┬───────┘ │
│       │                               │         │
└───────┼───────────────────────────────┼─────────┘
        │                               │
        │                               ▼
        │                    ┌────────────────────┐
        │                    │  高德地图 Web API    │
        │                    │  restapi.amap.com   │
        │                    └────────────────────┘
        │
        ▼
   SSE Event (tool_result)
   → push to 前端
```

### 使用的 Spring-AI 机制

| 机制 | 用法 |
|------|------|
| **spring-ai-starter-mcp-client** | yml 配置 → Spring AI 自动启动 MCP 子进程 + 注册 ToolCallback |
| **MCP stdio transport** | stdin/stdout JSON-RPC 2.0 通信 |
| **ToolCallbackProvider** | MCP Client 将 amap-maps 工具注册为 `ToolCallbackProvider` Bean |
| **ObjectProvider** | `ObjectProvider<ToolCallbackProvider>` — MCP 不可用时容错，不影响启动 |
| **ToolCallbacks.from()** | `ToolCallbacks.from(new TerminateTool())` — 普通 @Tool 对象转 ToolCallback |
| **ToolCallback** | MCP 工具和本地 @Tool 工具统一接口，LLM 不区分 |

**关键设计**：
1. `ObjectProvider` 容错注入 — MCP 子进程启动失败（如 npx 不可用）时，应用不挂，只是没有地图工具
2. `isAmapTool()` 工具名筛选 — 只有 YuManusAgent 加载地图工具，代码工匠/学术研究员/恋爱大师不加载
3. Linux 部署：`MCP_NPX_CMD=npx`（不是 npx.cmd），环境变量 `AMAP_MAPS_API_KEY` 必须设置
4. 包版本 `0.0.8` — npm 上 1.0.x 不存在，必须锁版本
