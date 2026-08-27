# ry-ai-agent 数据流转全景文档

> 追踪每一步：入参、传给谁、中间对象、工具调用参数、返回值、SSE 输出、存入数据库/向量库的数据结构  
> 生成日期 2026-08-25 | 基于 72 个 Java 源文件全量精读

---

## 一、普通聊天会话完整数据流

以用户发送 "帮我搜索 Transformer 相关论文" 为例，路由到学术研究员。

### 1.1 前端 → HTTP 请求

```
前端 ChatView.vue
  │
  │  POST /api/router/chat/sse
  │  Content-Type: application/json
  │  Authorization: Bearer eyJhbGci...
  │
  │  RequestBody → ChatSseRequest {
  │      message:    "帮我搜索 Transformer 相关论文"   // String, 必填
  │      sessionId:  "a1b2c3d4e5f6..."                 // String, 32位hex UUID
  │      attachments: null                               // List<FileAttachmentDTO>, 可选
  │  }
  │
  ▼
```

### 1.2 Security Filter 链

```
JwtAuthenticationFilter.doFilterInternal()
  │
  │  入参: HttpServletRequest
  │  ① 从 Header "Authorization: Bearer <token>" 提取 JWT
  │     或从 ?token=<token> 提取（SSE EventSource 兼容）
  │  ② JwtUtil.validateToken(token)
  │     返回: boolean (密钥 ≥32字节 HMAC-SHA)
  │  ③ JwtUtil.getUserIdFromToken(token) → "admin"
  │     JwtUtil.getRoleFromToken(token)   → "ADMIN"
  │  ④ SecurityContext.setAuthentication(
  │       new UsernamePasswordAuthenticationToken("admin", null, [ROLE_ADMIN])
  │    )
  │
  ▼
RateLimitFilter.doFilterInternal()
  │
  │  入参: HttpServletRequest, HttpServletResponse, FilterChain
  │  ① 提取 userId = "admin"
  │  ② 检查 RateBucket: Map<userId, {count, windowStart}>
  │     窗口: 60秒, 上限: 30 次/分钟
  │     超限 → 返回 429 {"error":"Rate limit exceeded"}
  │  ③ 放行 → chain.doFilter()
  │
  ▼
```

### 1.3 RouterAgentController 路由分发

```
RouterAgentController.routerChatSsePost(ChatSseRequest request)
  │
  │  ① 提取字段:
  │     message    = "帮我搜索 Transformer 相关论文"
  │     sessionId  = "a1b2c3d4e5f6..."
  │     attachments = null
  │
  │  ② buildMessageWithAttachments(message, null, sessionId)
  │     → attachments 为 null, 原样返回 message
  │
  │  ③ 调用 routerChatSseInternal(message, sessionId)
  │
  ▼
routerChatSseInternal(message, sessionId)
  │
  │  ④ AgentRouter.route(message)
  │     ┌─────────────────────────────────────┐
  │     │ 入参: userInput = "帮我搜索Transformer相关论文" │
  │     │ 截取前 200 字符                              │
  │     │ ChatClient.builder(chatModel)               │
  │     │   .system(ROUTER_PROMPT)                    │
  │     │   .user(truncatedInput)                     │
  │     │   .call() → content                         │
  │     │ 返回: "academic"                             │
  │     └─────────────────────────────────────┘
  │
  │  ⑤ switch("academic") →
  │     sourceLabel = "学术研究员"
  │     agentType   = "academic_researcher"
  │
  │  ⑥ 用户消息落库:
  │     sessionService.saveMessage(
  │       sessionId = "a1b2c3d4e5f6...",
  │       agentType = "academic_researcher",
  │       role      = "user",
  │       content   = "帮我搜索 Transformer 相关论文",
  │       eventType = "user_message",
  │       stepNumber= 0
  │     )
  │     → INSERT INTO session_message (session_id, agent_type, role, content, event_type, step_number)
  │       VALUES ('a1b2c3d4e5f6...', 'academic_researcher', 'user', '帮我搜索...', 'user_message', 0)
  │
  │  ⑦ 构造 meta 事件:
  │     "{\"type\":\"meta\",\"source\":\"academic\",\"label\":\"学术研究员\"}"
  │
  │  ⑧ 调用 routeToAcademicResearcher(message, sessionId)
  │
  ▼
```

### 1.4 创建 Agent 实例 + 加载历史

```

针对下面每一项功能，找到对应的实现代码，解释：
1. 核心代码文件路径；
2. 关键方法；
3. 入参、返回值；
4. 内部执行逻辑一步一步拆解；
5. 使用了什么Spring‑AI机制（@Tool、Prompt、ChatClient、SSE等）。

功能清单：
‑ AgentRouter智能路由分发逻辑
‑ 自定义Skill：PdfParseSkill、ReferenceFormatSkill
‑ PGVector向量知识库检索 searchKnowledgeBase
‑ PDF上传文件安全校验、路径隔离、用户workspace目录隔离方案
‑ SSE流式输出给前端的实现
‑ 多智能体提示词(nextStepPrompt)驱动循环执行的机制
‑ MCP stdio子进程调用高德地图天气服务

每一个功能单独一节讲解。
```

### 1.5 ReAct 循环 & SSE 事件推送

```
AcademicResearcherAgent.runFlux("帮我搜索 Transformer 相关论文")
  │
  │  Flux.create(sink -> {
  │    state = RUNNING
  │    messageList.add(new UserMessage("帮我搜索 Transformer 相关论文"))
  │
  │    Schedulers.boundedElastic().schedule(() -> {
  │      ┌─────────── Step 1 ───────────┐
  │      │ emitSinkEvent(sink, "step", "Step 1/15", 1)
  │      │   → sink.next({"type":"step","content":"Step 1/15","step":1,"timestamp":"2026-08-25 15:30:01"})
  │      │
  │      │ thinkForStream(sink, 1):
  │      │   ① nextStepPrompt → new UserMessage(nextStepPrompt) → messageList.add()
  │      │   ② emitSinkEvent(sink, "thinking", "正在分析问题...", 1)
  │      │      → sink.next({"type":"thinking","content":"正在分析问题...","step":1,...})
  │      │   ③ Prompt prompt = new Prompt(messageList, chatOptions)
  │      │      chatClient.prompt(prompt).system(systemPrompt).toolCallbacks(availableTools).call()
  │      │      → ChatResponse { result.output = AssistantMessage {
  │      │            text: "我需要搜索Transformer相关论文...",
  │      │            toolCalls: [ToolCall {
  │      │              name: "searchPapers",
  │      │              arguments: "{\"query\":\"transformer attention mechanism\",\"source\":\"all\",\"maxResults\":10}"
  │      │            }]
  │      │          }
  │      │        }
  │      │   ④ 遍历 toolCalls:
  │      │      ToolResultFormatter.sanitizeToolCallArgs(args)  // 路径脱敏
  │      │      emitSinkEvent(sink, "tool_call",
  │      │        "Tool: searchPapers, Args: {\"query\":\"transformer attention mechanism\",...}",
  │      │        1, "searchPapers")
  │      │      → sink.next({"type":"tool_call","content":"Tool: searchPapers, Args:...","step":1,"toolName":"searchPapers",...})
  │      │   ⑤ return true  // 需要执行工具
  │      │
  │      │ actForStream(sink, 1):
  │      │   ① toolCallingManager.executeToolCalls(prompt, toolCallChatResponse)
  │      │      → ToolExecutionResult {
  │      │           conversationHistory: [..., ToolResponseMessage {
  │      │             responses: [ToolResponse {
  │      │               name: "searchPapers",
  │      │               responseData: "📖 找到 8 篇论文...\n1. Attention Is All You Need..."
  │      │             }]
  │      │           }]
  │      │         }
  │      │   ② 遍历 responses:
  │      │      summary = ToolResultFormatter.formatSummary("searchPapers", rawResult)
  │      │        → "📖 找到 8 篇论文..."
  │      │      emitSinkEvent(sink, "tool_result", summary, 1, "searchPapers", rawResult)
  │      │        → sink.next({
  │      │             "type":"tool_result",
  │      │             "content":"📖 找到 8 篇论文...",  // 用户可读摘要
  │      │             "step":1,
  │      │             "toolName":"searchPapers",
  │      │             "detail":"📖 找到 8 篇论文...",  // 原始完整数据
  │      │             "timestamp":"..."
  │      │           })
  │      │   ③ setMessageList(toolExecutionResult.conversationHistory())
  │      │   ④ 检查 doTerminate → 未调用 → state 仍 RUNNING
  │      └─────────────────────────────┘
  │
  │      ... 后续 Step 2/3/... 重复 think→act ...
  │
  │      ┌─────────── 最终 Step ───────────┐
  │      │ thinkForStream → toolCalls 为空  │
  │      │   → messageList.add(assistantMessage)  // LLM 最终回答
  │      │   → return false                    // 不再需要工具
  │      │
  │      │ getFinalAnswer():
  │      │   从 messageList 倒序找最后一条 AssistantMessage.getText()
  │      │   → "基于多源检索，以下是对 Transformer 的综述..."
  │      │
  │      │ emitSinkEvent(sink, "answer", finalAnswer, currentStep)
  │      │   → sink.next({
  │      │        "type":"answer",
  │      │        "content":"基于多源检索，以下是对 Transformer 的综述...",
  │      │        "step":5,
  │      │        "timestamp":"2026-08-25 15:30:45"
  │      │      })
  │      │
  │      │ emitSinkEvent(sink, "done", "Research completed", currentStep)
  │      │   → sink.next({"type":"done","content":"Research completed","step":5,...})
  │      │
  │      │ sink.complete()
  │      └──────────────────────────────────┘
  │    });
  │  });
```

### 1.6 Controller 包装 SSE + 落库

```
routeToAcademicResearcher() 继续处理 agent.runFlux() 的输出:
  │
  │  .doOnNext(data → {
  │     // data 是 JSON 字符串，如 {"type":"answer","content":"基于...","step":5}
  │     if (data.contains("\"type\":\"answer\"")) {
  │       ObjectMapper mapper = new ObjectMapper();
  │       var node = mapper.readTree(data);
  │       fullResponse.append(node.get("content").asText());  // 累积 answer 文本
  │       lastStep.set(node.get("step").asInt());
  │     }
  │  })
  │
  │  .doOnComplete(() → {
  │     // answer 落库
  │     sessionService.saveMessage(
  │       sessionId   = "a1b2c3d4e5f6...",
  │       agentType   = "academic_researcher",
  │       role        = "assistant",
  │       content     = "基于多源检索，以下是对 Transformer 的综述...",
  │       eventType   = "answer",
  │       stepNumber  = 5
  │     )
  │     → INSERT INTO session_message (session_id, agent_type, role, content, event_type, step_number)
  │       VALUES ('a1b2c3d4e5f6...', 'academic_researcher', 'assistant', '基于...', 'answer', 5)
  │  })
  │
  │  .map(data → ServerSentEvent.<String>builder()
  │     .event("message")       // SSE event 字段
  │     .data(data)             // SSE data 字段 = JSON 字符串
  │     .build())
  │
  │  最终返回: Flux.concat(metaFlux, agentFlux)
  │    = [meta事件] + [step,thinking,tool_call,tool_result,...,answer,done]
```

### 1.7 前端 EventSource 消费

```
前端 EventSource("/api/router/chat/sse?message=...&token=...")
  │
  │  接收 SSE 事件流（每条 event: message, data: {...}）:
  │
  │  ① {"type":"meta","source":"academic","label":"学术研究员"}
  │     → 前端显示"学术研究员"图标/标签
  │
  │  ② {"type":"step","content":"Step 1/15","step":1,...}
  │     → 进度条 "1/15"
  │
  │  ③ {"type":"thinking","content":"正在分析问题...","step":1,...}
  │     → 思考气泡动画
  │
  │  ④ {"type":"tool_call","content":"Tool: searchPapers, Args:...","toolName":"searchPapers",...}
  │     → 工具调用卡片（折叠）
  │
  │  ⑤ {"type":"tool_result","content":"📖 找到 8 篇论文...","toolName":"searchPapers","detail":"...",...}
  │     → 工具结果卡片（可展开查看 detail）
  │
  │  ... 重复 thinking/tool_call/tool_result ...
  │
  │  ⑥ {"type":"answer","content":"基于多源检索...","step":5,...}
  │     → 最终回答（写入前端 msg.content，触发后端落库）
  │
  │  ⑦ {"type":"done","content":"Research completed","step":5,...}
  │     → 关闭 EventSource，结束流
  │
  ▼  完成
```

---

## 二、PDF 上传 → 解析 → 向量入库 → 检索 → RAG 回答

### 2.1 PDF 上传

```
前端: <input type="file" accept=".pdf">
  │
  │  POST /api/workspace/upload
  │  Content-Type: multipart/form-data
  │  参数: file=MultipartFile, userId="admin"(可选)
  │
  ▼
FileUploadController.uploadPdf(MultipartFile file, String userId)
  │
  │  ① 空文件校验 → file.isEmpty()
  │  ② 大小校验 → file.getSize() ≤ 50MB
  │  ③ 文件名校验 → fileName.contains("..") 防穿越 + SAFE_FILENAME_PATTERN 正则
  │  ④ 类型校验 → fileName.endsWith(".pdf")
  │  ⑤ 写入磁盘:
  │     workspace = workspaceConfig.getUserWorkspacePath(userId, "academic-researcher")
  │               = "/opt/ry-ai-agent/workspace/admin/academic-researcher"
  │     uploadsDir = workspace + "/uploads"
  │     safeFileName = "1724582400000_attention-is-all-you-need.pdf"
  │     dest = uploadsDir + "/" + safeFileName
  │     file.transferTo(dest)
  │  ⑥ 二次路径校验 → dest.startsWith(workspace)
  │
  │  返回 JSON:
  │  {
  │    "success": true,
  │    "filePath": "uploads/1724582400000_attention-is-all-you-need.pdf",  // 相对路径
  │    "fileName": "attention-is-all-you-need.pdf"                          // 原始文件名
  │  }
  │
  ▼ 前端拿到 filePath + fileName，随聊天请求一起发送
```

### 2.2 前端发送带附件的聊天请求

```
前端 ChatView.vue
  │
  │  POST /api/router/chat/sse
  │  Body: ChatSseRequest {
  │    message:    "请帮我分析这篇论文的核心贡献",
  │    sessionId:  "a1b2c3d4e5f6...",
  │    attachments: [
  │      FileAttachmentDTO {
  │        filePath:   "uploads/1724582400000_attention-is-all-you-need.pdf",
  │        sourceName: "attention-is-all-you-need.pdf"
  │      }
  │    ]
  │  }
  │
  ▼
RouterAgentController.routerChatSsePost()
  │
  │  buildMessageWithAttachments(message, attachments, sessionId):
  │    → "[用户已上传以下PDF文档，请优先执行解析入库流程：parsePdfText(filePath) → storePdfToVector(documentText, sourceName, sessionId)]\n\n"
  │    + "- 文件名: attention-is-all-you-need.pdf | 服务器路径: uploads/1724582400000_attention-is-all-you-need.pdf\n"
  │    + "\n当前会话 sessionId: a1b2c3d4e5f6...\n\n"
  │    + "用户问题: 请帮我分析这篇论文的核心贡献"
  │
  │  → enrichedMessage 传给 agentRouter.route() → "academic"
  │  → routeToAcademicResearcher(enrichedMessage, sessionId)
```

### 2.3 Agent 调用 parsePdfText

```
AcademicResearcherAgent ReAct Step 1:
  │
  │  thinkForStream → LLM 决定调用 parsePdfText
  │  toolCall: { name: "parsePdfText", arguments: "{\"filePath\":\"uploads/1724582400000_attention-is-all-you-need.pdf\"}" }
  │
  ▼
PdfParseSkill.parsePdfText(filePath)
  │
  │  入参: filePath = "uploads/1724582400000_attention-is-all-you-need.pdf"
  │
  │  ① 基本校验: 非空、无 ".."、以 .pdf 结尾
  │  ② 路径解析:
  │     相对路径 → baseDir = workspaceConfig.getUserWorkspacePath("default", "academic-researcher")
  │     resolved = Paths.get(baseDir, filePath).toAbsolutePath().normalize()
  │     = "/opt/ry-ai-agent/workspace/default/academic-researcher/uploads/1724582400000_attention-is-all-you-need.pdf"
  │  ③ validateInWorkspace(resolved) → 确保 resolved 在 basePath 内
  │  ④ 文件存在校验 + 大小 ≤ 50MB
  │  ⑤ PDFBox 解析:
  │     PDDocument document = Loader.loadPDF(pdfFile)
  │     PDFTextStripper stripper → stripper.getText(document)
  │     → rawText: 完整 PDF 文本
  │  ⑥ 文本清洗 cleanText():
  │     - 去除控制字符（保留 \n \t）
  │     - 统一换行符 \r\n → \n
  │     - 合并连续空行（3+ 换行 → 2 换行）
  │     - 行首尾空白去除
  │     - 行内连续空格 → 单个空格
  │  ⑦ 截断保护: cleanedText.length() > 50000 → 截取前 50000 字符
  │
  │  返回 String:
  │  "PDF parsed successfully.\n"
  │  "File: 1724582400000_attention-is-all-you-need.pdf\n"
  │  "Pages: 12\n"
  │  "Characters: 45832\n"
  │  "---\n"
  │  "Attention Is All You Need\nVaswani et al.\nAbstract...\n..."
  │
  │  SSE 输出:
  │  {"type":"tool_result","content":"📄 PDF解析成功: 1724582400000_attention-is-all-you-need.pdf (12页, 45832字符)","toolName":"parsePdfText",...}
```

### 2.4 Agent 调用 storePdfToVector

```
AcademicResearcherAgent ReAct Step 2:
  │
  │  LLM 看到解析结果后，决定调用 storePdfToVector
  │  toolCall: {
  │    name: "storePdfToVector",
  │    arguments: "{\"documentText\":\"Attention Is All You Need...\",\"sourceName\":\"attention-is-all-you-need.pdf\",\"sessionId\":\"a1b2c3d4e5f6...\",\"filePath\":\"/opt/ry-ai-agent/workspace/default/academic-researcher/uploads/1724582400000_attention-is-all-you-need.pdf\"}"
  │  }
  │
  ▼
PdfVectorStoreSkill.storePdfToVector(documentText, sourceName, sessionId, filePath)
  │
  │  入参:
  │    documentText = "Attention Is All You Need\nVaswani et al.\n..."  (解析后的纯文本)
  │    sourceName   = "attention-is-all-you-need.pdf"
  │    sessionId    = "a1b2c3d4e5f6..."
  │    filePath     = "/opt/ry-ai-agent/workspace/.../1724582400000_attention-is-all-you-need.pdf" (可选)
  │
  │  ① 基本校验: 非空、≥50 字符、sourceName 非空、sessionId 非空
  │  ② 截断保护: text.length() > 150000 → 截取
  │  ③ 创建 Document:
  │     metadata = {
  │       "sourceName": "attention-is-all-you-need.pdf",
  │       "sessionId": "a1b2c3d4e5f6...",
  │       "type": "pdf-upload",
  │       "filePath": "/opt/ry-ai-agent/.../1724582400000_attention-is-all-you-need.pdf"
  │     }
  │     Document doc = new Document(text, metadata)
  │
  │  ④ 文本切片:
  │     TokenTextSplitter(800, 120, 10, 5000, true)
  │     chunkSize=800 tokens, overlap=120 tokens
  │     → List<Document> chunks  (例: 58 个 chunk)
  │
  │  ⑤ 每个 chunk 补充元数据:
  │     chunkMeta = {
  │       "sourceName":   "attention-is-all-you-need.pdf",
  │       "sessionId":    "a1b2c3d4e5f6...",
  │       "type":         "pdf-upload",
  │       "chunkIndex":   0,
  │       "totalChunks":  58,
  │       "filePath":     "/opt/ry-ai-agent/.../1724582400000_attention-is-all-you-need.pdf"
  │     }
  │     chunks.set(i, new Document(chunk.getId(), chunk.getText(), chunkMeta))
  │
  │  ⑥ 幂等入库:
  │     academicKnowledgeBase.deleteBySourceAndSession(sourceName, sessionId)
  │     → DELETE FROM academic_vectors WHERE metadata->>'sourceName'=? AND metadata->>'sessionId'=?
  │
  │  ⑦ 写入 PGVector:
  │     academicKnowledgeBase.addDocuments(chunks)
  │     → 每个chunk: 调用 DashScope text-embedding-v2 生成 1536 维向量
  │     → INSERT INTO academic_vectors (id, content, metadata, embedding)
  │       VALUES (UUID, chunk文本, chunkMeta JSONB, vector(1536))
  │     （Spring AI PgVectorStore 内部批量执行）
  │
  │  返回 String:
  │  "PDF document stored to vector database successfully.\n"
  │  "Source: attention-is-all-you-need.pdf\n"
  │  "Session: a1b2c3d4e5f6...\n"
  │  "Chunks: 58\n"
  │  "Total characters: 45832\n"
  │  "You can now use searchKnowledgeBase with sessionId='a1b2c3d4e5f6...' to retrieve content from this document."
  │
  │  PGVector 数据结构:
  │  ┌───────────────────────────────────────────────────────────────────┐
  │  │ academic_vectors 表                                              │
  │  │ id        | UUID (Spring AI 自动生成)                             │
  │  │ content   | "The dominant sequence transduction models are..."    │
  │  │ metadata  | {                                                     │
  │  │             "sourceName": "attention-is-all-you-need.pdf",        │
  │  │             "sessionId": "a1b2c3d4e5f6...",                       │
  │  │             "type": "pdf-upload",                                  │
  │  │             "chunkIndex": 0,                                       │
  │  │             "totalChunks": 58,                                     │
  │  │             "filePath": "/opt/ry-ai-agent/.../1724582400000_..."   │
  │  │             "distance": 0.12  (查询时由 PGVector 填入)            │
  │  │           }                                                        │
  │  │ embedding | [0.023, -0.015, 0.047, ...] (1536 维 float)          │
  │  └───────────────────────────────────────────────────────────────────┘
```

### 2.5 Agent 调用 searchKnowledgeBase 检索

```
AcademicResearcherAgent ReAct Step 3:
  │
  │  LLM 决定查询知识库
  │  toolCall: {
  │    name: "searchKnowledgeBase",
  │    arguments: "{\"query\":\"Transformer self-attention mechanism\",\"sessionId\":\"a1b2c3d4e5f6...\"}"
  │  }
  │
  ▼
KnowledgeBaseSearchTool.searchKnowledgeBase(query, sessionId)
  │
  │  入参:
  │    query     = "Transformer self-attention mechanism"
  │    sessionId = "a1b2c3d4e5f6..."
  │
  │  ① AcademicKnowledgeBase.search(query, sessionId):
  │     FilterExpressionBuilder builder = new FilterExpressionBuilder()
  │     builder.eq("sessionId", sessionId)   // 会话隔离过滤
  │
  │     VectorStoreDocumentRetriever retriever = VectorStoreDocumentRetriever.builder()
  │       .vectorStore(academicVectorStore)           // academic_vectors 表
  │       .similarityThreshold(0.7)                   // 余弦相似度 ≥ 0.7
  │       .topK(5)                                    // 返回 top 5
  │       .filterExpression(builder.build())
  │       .build()
  │
  │     List<Document> results = retriever.retrieve(query)
  │     → PGVector 执行:
  │       SELECT *, embedding <=> :query_vector AS distance
  │       FROM academic_vectors
  │       WHERE metadata->>'sessionId' = 'a1b2c3d4e5f6...'
  │       ORDER BY embedding <=> :query_vector
  │       LIMIT 5
  │
  │  ② 格式化结果:
  │     每个 Document → "📄 [chunk 0/58] attention-is-all-you-need.pdf\n距离: 0.12\n内容: The dominant..."
  │
  │  返回 String (5 条匹配):
  │  "📚 知识库检索到 5 条相关结果（sessionId: a1b2c3d4e5f6...）:\n\n"
  │  "1. 📄 [chunk 0/58] attention-is-all-you-need.pdf\n   相似度: 0.88\n   内容: The dominant sequence transduction models...\n\n"
  │  "2. 📄 [chunk 3/58] attention-is-all-you-need.pdf\n   ...\n"
```

### 2.6 Agent 最终 RAG 回答

```
AcademicResearcherAgent ReAct 后续 Step:
  │
  │  LLM 综合知识库检索结果 + 自身知识，生成最终回答
  │  thinkForStream → toolCalls 为空 → messageList.add(finalAnswer)
  │
  │  getFinalAnswer() → "根据对论文的深度解析，Transformer 的核心贡献包括：\n1. 自注意力机制...\n2. ..."
  │
  │  SSE 输出:
  │  {"type":"answer","content":"根据对论文的深度解析，Transformer 的核心贡献包括：...","step":4,...}
  │  {"type":"done","content":"Research completed","step":4,...}
  │
  │  answer 落库 → session_message
```

---

## 三、学术研究员：searchPapers → formatArxivReference → generateReport

### 3.1 searchPapers（arXiv 数据源）

```
AcademicResearcherAgent ReAct Step:
  │
  │  LLM 决定调用 searchPapers
  │  toolCall: {
  │    name: "searchPapers",
  │    arguments: "{\"query\":\"transformer attention\",\"source\":\"arxiv\",\"maxResults\":5}"
  │  }
  │
  ▼
PaperSearchTool.searchPapers(query, source, yearFrom, yearTo, maxResults)
  │
  │  入参:
  │    query      = "transformer attention"
  │    source     = "arxiv"
  │    yearFrom   = null
  │    yearTo     = null
  │    maxResults = 5
  │
  │  ┌─────── arXiv 搜索 ───────┐
  │  │ 标题查询检测: isTitleQuery("transformer attention")            │
  │  │   → 5+词含虚词? → false → 使用 all: 前缀                     │
  │  │                                                                │
  │  │ URL 构建:                                                      │
  │  │   https://export.arxiv.org/api/query?search_query=all:         │
  │  │   transformer+attention&start=0&max_results=5                 │
  │  │   + sortBy=submittedDate&sortOrder=descending                 │
  │  │                                                                │
  │  │ HTTP GET → Atom XML 响应                                       │
  │  │                                                                │
  │  │ 解析 XML:                                                      │
  │  │   <entry>                                                      │
  │  │     <id>http://arxiv.org/abs/1706.03762v5</id>                │
  │  │     <title>Attention Is All You Need</title>                   │
  │  │     <author><name>Vaswani</name></author>                      │
  │  │     <summary>The dominant sequence transduction models...</summary>│
  │  │     <published>2017-06-12T17:39:06Z</published>               │
  │  │   </entry>                                                     │
  │  │                                                                │
  │  │ 提取字段:                                                      │
  │  │   arxivId = "1706.03762"  (去版本号 v5)                        │
  │  │   title   = "Attention Is All You Need"                        │
  │  │   authors = ["Vaswani", "Shazeer", "Parmar", ...]             │
  │  │   abstract = "The dominant sequence transduction models..."     │
  │  │   year    = 2017                                               │
  │  │   evidenceLevel = "B" (preprint)                               │
  │  └──────────────────────────────────────┘
  │
  │  ┌─────── OpenAlex 搜索 ───────┐
  │  │ URL: https://api.openalex.org/works?                         │
  │  │   filter=default.search:transformer+attention                │
  │  │   &sort=cited_by_count:desc                                  │
  │  │   &per_page=5                                                │
  │  │   &select=id,doi,title,publication_year,cited_by_count,...   │
  │  │   &mailto=xxx@qq.com                                         │
  │  │                                                               │
  │  │ HTTP GET → JSON 响应                                          │
  │  │                                                               │
  │  │ 解析 JSON:                                                    │
  │  │   title = 从 result.title 提取                                │
  │  │   authors = 从 result.authorships[].author.display_name       │
  │  │   abstract = reconstructAbstract(inverted_index)              │
  │  │   citedByCount = result.cited_by_count                       │
  │  │   doi = result.doi                                            │
  │  │   evidenceLevel: type="article" → "A", else → "B"            │
  │  │   arxivId = 从 ids.openalex 中提取 (如有)                     │
  │  └──────────────────────────────────┘
  │
  │  去重: deduplicatePapers(allPapers) → 按标题相似度, OpenAlex 优先
  │
  │  自动缓存: cacheSearchResults(papers)
  │    → 每篇论文的 abstract → AcademicKnowledgeBase.ingestAbstract()
  │    → INSERT INTO academic_vectors (content=abstract, metadata={paperId,sourceName,sessionId,arxivId}, embedding)
  │
  │  返回 String:
  │  "📚 论文搜索结果（共 5 篇，来源: arxiv+openalex）:\n\n"
  │  "1. 📖 Attention Is All You Need\n"
  │  "   作者: Vaswani A, Shazeer N, Parmar N, et al\n"
  │  "   来源: arXiv:1706.03762 | 证据等级: B\n"
  │  "   引用数: 98000+\n"
  │  "   摘要: The dominant sequence transduction models...\n"
  │  "   链接: https://arxiv.org/abs/1706.03762\n\n"
  │  "2. ..."
```

### 3.2 formatArxivReference

```
AcademicResearcherAgent ReAct Step:
  │
  │  LLM 对每篇有 arxivId 的论文调用 formatArxivReference
  │  toolCall: {
  │    name: "formatArxivReference",
  │    arguments: "{\"arxivId\":\"1706.03762\"}"
  │  }
  │
  ▼
ReferenceFormatSkill.formatArxivReference(arxivId)
  │
  │  入参: arxivId = "1706.03762"
  │
  │  ① 清洗: sanitizeArxivId("1706.03762")
  │     → 去除前缀 arxiv: → 去除版本号 v\d+ → "1706.03762"
  │     → 格式验证: \d{4}\.\d{4,6} → 通过
  │
  │  ② 调用 arXiv API:
  │     URL = "https://export.arxiv.org/api/query?id_list=1706.03762"
  │     → HTTP GET (maxRedirectCount=3, timeout=30s)
  │     → Atom XML 响应
  │
  │  ③ 解析 XML:
  │     title   = "Attention Is All You Need"
  │     authors = ["Ashish Vaswani", "Noam Shazeer", "Niki Parmar", ...]
  │     year    = "2017"
  │     paperUrl = "https://arxiv.org/abs/1706.03762"
  │
  │  ④ GB/T 7714 格式化:
  │     formatAuthorName("Ashish Vaswani") → "VASWANI A"
  │     formatAuthorName("Noam Shazeer")   → "SHAZEER N"
  │     ... 3人以上 → 前3人 + "et al"
  │
  │  返回 String:
  │  "VASWANI A, SHAZEER N, PARMAR N, et al. Attention Is All You Need[EB/OL]. arXiv preprint arXiv:1706.03762, 2017. https://arxiv.org/abs/1706.03762"
  │
  │  SSE 输出:
  │  {"type":"tool_result","content":"📝 参考文献: VASWANI A, SHAZEER N...","toolName":"formatArxivReference",...}
```

### 3.3 generateReport

```
AcademicResearcherAgent ReAct Step:
  │
  │  LLM 收集所有内容后调用 generateReport
  │  toolCall: {
  │    name: "generateReport",
  │    arguments: "{\"title\":\"Transformer Survey\",\"content\":\"# Transformer Survey\\n\\n## Abstract\\n...\\n\\n## References\\n1. VASWANI A...\",\"format\":\"pdf\",\"template\":\"academic\"}"
  │  }
  │
  ▼
ReportGeneratorTool.generateReport(title, content, format, template, outputPath)
  │
  │  入参:
  │    title     = "Transformer Survey"
  │    content   = "# Transformer Survey\n\n## Abstract\nEnglish abstract...\n\n## 摘要\n中文摘要...\n\n## 1. Introduction\n...\n\n## References\n1. VASWANI A, SHAZEER N, et al. Attention Is All You Need..."
  │    format    = "pdf"
  │    template  = "academic"
  │    outputPath = null (自动生成)
  │
  │  ① 确定输出路径:
  │     timestamp = "20260825_153500"
  │     safeTitle = "Transformer_Survey"
  │     fileName  = "reports/Transformer_Survey_20260825_153500.pdf"
  │
  │  ② 安全校验: validatePath() + workspaceConfig.validatePathBelongsToUser()
  │
  │  ③ 生成 PDF (iText 7):
  │     PdfWriter writer = new PdfWriter(outputPath)
  │     PdfDocument pdf = new PdfDocument(writer)
  │     Document document = new Document(pdf)
  │     FontProvider fontProvider → 中文字体支持
  │
  │     封面标题: "Transformer Survey" (fontSize=20, CENTER)
  │     生成时间: "Generated: 2026-08-25 15:35:00" (fontSize=10, CENTER)
  │
  │     正文按 "\n\n" 分段:
  │     "## " → h2 (fontSize=16)
  │     "### " → h3 (fontSize=14)
  │     "| " → 表格 (fontSize=9)
  │     其他 → 普通段落 (fontSize=11)
  │
  │     document.close()
  │
  │  ④ 磁盘文件:
  │     /opt/ry-ai-agent/workspace/admin/academic-researcher/reports/Transformer_Survey_20260825_153500.pdf
  │     大小: 例 245KB
  │
  │  返回 String (buildResult):
  │  "{\"success\":true,\"message\":\"OK\",\"fileName\":\"Transformer_Survey_20260825_153500.pdf\",\"fileSize\":250880}"
  │
  │  SSE 输出:
  │  {"type":"tool_result","content":"📝 报告生成成功: Transformer_Survey_20260825_153500.pdf (245.9 KB)","toolName":"generateReport","detail":"{\"success\":true,...}",...}
```

---

## 四、MCP 高德天气工具调用链路

### 4.1 路由到 YuManusAgent

```
用户: "北京今天天气怎么样"
  │
  │  POST /api/router/chat/sse
  │  Body: { message: "北京今天天气怎么样", sessionId: "xyz..." }
  │
  ▼
RouterAgentController → AgentRouter.route("北京今天天气怎么样") → "general"
  │
  ▼ routeToGeneral(message, sessionId)
```

### 4.2 AgentOrchestrator 创建 YuManusAgent + 加载 MCP 工具

```
AgentOrchestrator.routeToGeneral(userMessage, sessionId)
  │
  │  ① buildYuManusTools(sessionId):
  │     tools = [TerminateTool]
  │
  │     mcpToolCallbackProvider = mcpToolCallbackProviderProvider.getIfAvailable()
  │     → spring-ai-starter-mcp-client 自动注入的 ToolCallbackProvider
  │     → MCP Client 通过 npx -y @amap/amap-maps-mcp-server@0.0.8 启动子进程
  │     → 子进程暴露工具（Spring AI MCP Client 自动发现并注册）
  │
  │     mcpTools = mcpToolCallbackProvider.getToolCallbacks()
  │     → 例: [
  │         ToolCallback { name: "amap-maps_weather",       definition: { name, description, inputSchema } },
  │         ToolCallback { name: "amap-maps_geo",           ... },
  │         ToolCallback { name: "amap-maps_direction",     ... },
  │         ToolCallback { name: "amap-maps_search_poi",    ... },
  │         ToolCallback { name: "amap-maps_regeocode",     ... },
  │       ]
  │
  │     isAmapTool(name) → name.startsWith("amap") || contains("amap-maps")
  │     → 筛选后全部加入 tools
  │
  │     最终 tools = [TerminateTool, amap-maps_weather, amap-maps_geo, amap-maps_direction, amap-maps_search_poi, amap-maps_regeocode]
  │
  │  ② new YuManusAgent(yuManusTools, dashscopeChatModel, temperature=0.7, maxSteps=5)
  │
  │  ③ loadHistoryMessages(agent, sessionId)
  │
  │  ④ agent.runFlux(userMessage)
```

### 4.3 MCP 工具调用数据流

```
YuManusAgent.runFlux("北京今天天气怎么样")
  │
  │  Step 1 thinkForStream:
  │    LLM 返回 toolCalls: [{
  │      name: "amap-maps_weather",
  │      arguments: "{\"city\":\"北京\"}"
  │    }]
  │
  │    SSE: {"type":"tool_call","content":"Tool: amap-maps_weather, Args: {\"city\":\"北京\"}","toolName":"amap-maps_weather",...}
  │
  │  Step 1 actForStream:
  │    toolCallingManager.executeToolCalls(prompt, toolCallChatResponse)
  │    │
  │    │  Spring AI ToolCallingManager 执行流程:
  │    │  ① 匹配 toolName="amap-maps_weather" → 找到 MCP ToolCallback
  │    │  ② 解析 arguments → Map {"city": "北京"}
  │    │  ③ ToolCallback.call(arguments)
  │    │     │
  │    │     │  MCP Client 内部执行:
  │    │     │  ① 构造 JSON-RPC 请求:
  │    │     │     {"jsonrpc":"2.0","method":"tools/call","params":{"name":"amap-maps_weather","arguments":{"city":"北京"}},"id":1}
  │    │     │  ② 通过 stdin 发送给 amap-maps-mcp-server 子进程 (npx)
  │    │     │  ③ amap-maps-mcp-server 子进程:
  │    │     │     - 解析 city="北京"
  │    │     │     - 调用高德天气 API: https://restapi.amap.com/v3/weather/weatherInfo?city=北京&key=2698c7ee...
  │    │     │     - 获取天气 JSON: {"status":"1","lives":[{"province":"北京","weather":"晴","temperature":"32",...}]}
  │    │     │     - 格式化返回
  │    │     │  ④ 从 stdout 读取 JSON-RPC 响应:
  │    │     │     {"jsonrpc":"2.0","result":{"content":[{"type":"text","text":"北京当前天气: 晴, 温度 32°C, ..."}]},"id":1}
  │    │     │  ⑤ Spring AI 解析 MCP 响应 → ToolResponse
  │    │     │
  │    │  → ToolExecutionResult {
  │    │       conversationHistory: [..., ToolResponseMessage {
  │    │         responses: [ToolResponse {
  │    │           name: "amap-maps_weather",
  │    │           responseData: "北京当前天气: 晴, 温度 32°C, 湿度 45%, 风力 东南风3级"
  │    │         }]
  │    │       }]
  │    │     }
  │
  │    ToolResultFormatter.formatSummary("amap-maps_weather", rawResult)
  │      → "🌤 天气查询结果: 北京当前天气: 晴, 温度 32°C..."
  │
  │    SSE: {"type":"tool_result","content":"🌤 天气查询结果: 北京当前天气: 晴...","toolName":"amap-maps_weather",...}
  │
  │  Step 2 thinkForStream:
  │    LLM 看到天气结果，决定调用 doTerminate
  │    toolCalls: [{ name: "doTerminate", arguments: "{}" }]
  │
  │  Step 2 actForStream:
  │    doTerminate() → "任务结束"
  │    → state = FINISHED
  │
  │  最终 answer:
  │    "北京今天天气晴朗，温度 32°C，湿度 45%，东南风3级。"
  │
  │  SSE 输出:
  │  {"type":"answer","content":"北京今天天气晴朗...","step":2,...}
  │  {"type":"done","content":"Task completed","step":2,...}
  │
  │  answer 落库:
  │    INSERT INTO session_message (session_id, agent_type, role, content, event_type, step_number)
  │    VALUES ('xyz...', 'yu_manus', 'assistant', '北京今天天气晴朗...', 'answer', 2)
```

### 4.4 addAgentSource 注入

```
AgentOrchestrator.routeToGeneral() 中:
  .map(data -> addAgentSource(data, "yu_manus"))

  对每条 SSE JSON 追加字段:
  {"type":"answer","content":"...","agent_source":"yu_manus",...}

  前端 ChatView.vue 解析 agent_source:
  - "academic_researcher" → 显示学术研究员图标
  - "code_craftsman"     → 显示代码工匠图标
  - "yu_manus"           → 显示通用助手图标
  - "love_app"           → 显示恋爱大师图标
```

---

## 五、会话持久化数据结构

### 5.1 agent_session 表

```sql
CREATE TABLE agent_session (
    id          UUID DEFAULT gen_random_uuid() PRIMARY KEY,   -- 内部主键
    session_id  VARCHAR(64) NOT NULL,           -- 前端生成的 32 位 hex UUID（跨表关联键）
    agent_type  VARCHAR(32) NOT NULL,           -- Agent 类型标识
    title       VARCHAR(256),                   -- 会话标题（LLM 自动生成 or 兜底前20字）
    user_id     VARCHAR(64),                    -- 用户 ID（NULL → 应用层 fallback "default"）
    created_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    is_deleted  BOOLEAN DEFAULT FALSE,          -- 软删除标记
    CONSTRAINT uk_session_agent UNIQUE (session_id, agent_type)
);
```

| 字段           | 含义                         | 写入时机                                | 示例值                                                                                            |
| ------------ | -------------------------- | ----------------------------------- | ---------------------------------------------------------------------------------------------- |
| `session_id` | 前端 ChatView 创建新对话时生成的 UUID | `SessionController.createSession()` | `"a1b2c3d4e5f6789012345678abcdef01"`                                                           |
| `agent_type` | Agent 类型                   | 创建时传入                               | `"code_craftsman"` / `"academic_researcher"` / `"love_app"` / `"yu_manus"` / `"collaboration"` |
| `title`      | 会话标题                       | 第一条用户消息后异步 LLM 生成                   | `"Transformer论文综述"`                                                                            |
| `user_id`    | 用户标识                       | 创建时传入                               | `"admin"` / `"default"`                                                                        |
| `is_deleted` | 软删除                        | `SessionController.deleteSession()` | `true` / `false`                                                                               |

**title 生成时机**:

- 用户消息 `saveMessage(role="user")` → `tryAsyncGenerateTitle()`
- 虚拟线程: `generateTitleByLLM(userMessage)` → LLM 返回 5-15 字标题
- 幂等: 只有 `title="新对话"` 时才触发
- 降级: LLM 失败 → 取用户消息前 20 字

### 5.2 session_message 表

```sql
CREATE TABLE session_message (
    id           UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    session_id   VARCHAR(64) NOT NULL,            -- 关联 agent_session.session_id
    agent_type   VARCHAR(32) NOT NULL,            -- 冗余字段，便于按 Agent 类型过滤
    role         VARCHAR(16) NOT NULL,             -- 消息角色
    content      TEXT,                              -- 消息内容
    tool_name    VARCHAR(64),                       -- 工具名称（仅 role=tool）
    tool_args    TEXT,                              -- 工具参数 JSON（仅 role=tool）
    tool_result  TEXT,                              -- 工具返回结果（仅 role=tool）
    step_number  INTEGER DEFAULT 0,                -- ReAct 步骤编号
    event_type   VARCHAR(32),                       -- SSE 事件类型
    token_count  INTEGER DEFAULT 0,                -- 消息 token 数
    created_at   TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    is_deleted   BOOLEAN DEFAULT FALSE
);
```

| 字段            | 含义        | 写入时机                                | 示例值                                                |
| ------------- | --------- | ----------------------------------- | -------------------------------------------------- |
| `role`        | 消息角色      | 每条消息                                | `"user"` / `"assistant"` / `"system"` / `"tool"`   |
| `content`     | 消息正文      | 每条消息                                | `"帮我搜索 Transformer 论文"` / `"基于多源检索..."`            |
| `event_type`  | SSE 事件类型  | 区分消息来源                              | `"user_message"` / `"answer"` / `"answer_partial"` |
| `step_number` | ReAct 步骤  | 对应 Agent 执行步骤                       | `0`(用户消息) / `5`(第5步回答)                             |
| `tool_name`   | 调用的工具名    | role=tool 时                         | `"searchPapers"`                                   |
| `tool_args`   | 工具入参 JSON | role=tool 时                         | `{"query":"transformer","maxResults":10}`          |
| `tool_result` | 工具返回值     | role=tool 时                         | `"📚 论文搜索结果..."`                                   |
| `is_deleted`  | 软删除       | `SessionController.deleteSession()` | `true`                                             |

**实际落库策略（当前代码）**:

- ✅ **用户消息**: `saveMessage(role="user", eventType="user_message")` — 每次请求必存
- ✅ **最终回答**: `saveMessage(role="assistant", eventType="answer")` — doOnComplete 回调存
- ✅ **取消回答**: `saveMessage(role="assistant", eventType="answer_partial")` — doOnCancel 回调存
- ❌ **中间过程**: thinking/tool_call/tool_result **不落库** — 只 SSE 推送前端展示

### 5.3 app_user 表

```sql
CREATE TABLE app_user (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    username      VARCHAR(50) NOT NULL UNIQUE,     -- 用户名
    password_hash VARCHAR(72) NOT NULL,             -- BCrypt 加密密码
    role          VARCHAR(20) NOT NULL DEFAULT 'USER', -- 角色: ADMIN / USER
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
```

| 字段              | 含义        | 写入时机      | 示例值                  |
| --------------- | --------- | --------- | -------------------- |
| `username`      | 登录用户名     | 注册/启动自动创建 | `"admin"`            |
| `password_hash` | BCrypt 哈希 | 注册/修改密码   | `"$2a$10$..."`       |
| `role`          | 角色        | 注册时       | `"ADMIN"` / `"USER"` |

**自动建 admin**: `UserService.ApplicationRunner.run()` → 启动时检查 admin 账号，不存在则创建。

### 5.4 academic_vectors 向量表

```sql
CREATE TABLE academic_vectors (
    id          UUID DEFAULT gen_random_uuid() PRIMARY KEY,  -- Spring AI 自动生成
    content     TEXT NOT NULL,                                 -- 文本块内容
    metadata    JSONB,                                         -- 元数据
    embedding   vector(1536)                                   -- 1536 维向量 (text-embedding-v2)
);
-- HNSW 索引: idx_academic_vectors_embedding (embedding vector_cosine_ops)
-- 元数据索引: idx_academic_vectors_paper_id ((metadata->>'paperId'))
```

| metadata 字段   | 含义       | 写入者                                   | 示例值                                            |
| ------------- | -------- | ------------------------------------- | ---------------------------------------------- |
| `sessionId`   | 会话隔离 ID  | PdfVectorStoreSkill / PaperSearchTool | `"a1b2c3d4e5f6..."`                            |
| `sourceName`  | 文档来源     | 同上                                    | `"attention-is-all-you-need.pdf"`              |
| `type`        | 数据类型     | 同上                                    | `"pdf-upload"` / `"paper-abstract"`            |
| `paperId`     | 论文 ID    | PaperSearchTool 自动缓存                  | `"W2137841923"`                                |
| `arxivId`     | arXiv ID | PaperSearchTool 自动缓存                  | `"1706.03762"`                                 |
| `chunkIndex`  | 分块序号     | PdfVectorStoreSkill                   | `0`                                            |
| `totalChunks` | 总块数      | PdfVectorStoreSkill                   | `58`                                           |
| `filePath`    | 磁盘路径     | PdfVectorStoreSkill (可选)              | `"/opt/ry-ai-agent/.../1724582400000_....pdf"` |
| `distance`    | 相似度距离    | PGVector 查询时自动填入                      | `0.12`                                         |

### 5.5 love_app_vectors 向量表

```sql
CREATE TABLE love_app_vectors (
    id          UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    content     TEXT NOT NULL,
    metadata    JSONB,                     -- 含 status 字段 (来源文件名倒数第4-6字符)
    embedding   vector(1536)
);
-- HNSW 索引: idx_love_app_vectors_embedding
```

**数据来源**: `LoveAppVectorStoreConfig` 启动时从 `classpath:document/*.md` 加载 → MyTokenTextSplitter(200,100) 切片 → MyKeywordEnricher(LLM 关键词增强) → 批量嵌入(25条/批) → 写入 love_app_vectors

### 5.6 会话数据写入时序图

```
时间线 →
────────────────────────────────────────────────────────────────────

前端发送请求
  │
  ├─[1]─ INSERT session_message (role=user, event_type=user_message)
  │         → 触发异步 LLM 标题生成
  │
  │  Agent ReAct 循环（SSE 推送中间事件，不落库）
  │    thinking    ─── SSE only ────────────────────────
  │    tool_call   ─── SSE only ────────────────────────
  │    tool_result ─── SSE only ────────────────────────
  │    (工具内部可能写 PGVector，如 searchPapers/storePdfToVector)
  │
  ├─[2]─ INSERT session_message (role=assistant, event_type=answer)
  │         ← doOnComplete 回调
  │
  │  OR (用户取消)
  ├─[2']─ INSERT session_message (role=assistant, event_type=answer_partial)
  │         ← doOnCancel 回调
  │
  ▼
SSE done → 前端关闭 EventSource
```

---

## 附录：SSE 事件 JSON 完整字段规范

### 通用事件结构

```json
{
  "type":       "thinking | tool_call | tool_result | step | answer | done | error | meta | handoff",
  "content":    "事件内容（用户可读摘要）",
  "step":       1,
  "timestamp":  "2026-08-25 15:30:01",
  "toolName":   "searchPapers",        // 仅 tool_call / tool_result
  "detail":     "原始完整数据...",       // 仅 tool_result（可展开）
  "agent_source": "academic_researcher" // 仅多 Agent 协作 / YuManus
}
```

### 各事件 content 格式

| type          | content 示例                                                | 说明                           |
| ------------- | --------------------------------------------------------- | ---------------------------- |
| `meta`        | `{"source":"academic","label":"学术研究员"}`                   | 路由来源标记（不遵循通用结构）              |
| `step`        | `"Step 3/15"`                                             | 进度提示                         |
| `thinking`    | `"正在分析问题..."`                                             | Agent 思考状态                   |
| `tool_call`   | `"Tool: searchPapers, Args: {\"query\":\"transformer\"}"` | 工具调用声明（Args 已脱敏）             |
| `tool_result` | `"📖 找到 8 篇论文..."`                                        | 工具执行摘要（detail 含原始数据）         |
| `answer`      | `"基于多源检索，以下是对 Transformer 的综述..."`                        | 最终回答（**唯一落库类型**）             |
| `done`        | `"Research completed"`                                    | 结束标记                         |
| `error`       | `"Think error: 服务内部异常"`                                   | 错误信息（已脱敏）                    |
| `handoff`     | `"学术研究完成，开始编码实现"`                                         | Agent 接力（仅 code+academic 协作） |
