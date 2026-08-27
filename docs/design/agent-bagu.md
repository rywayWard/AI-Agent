# AI Agent 八股文 — 基于 ry-ai-agent 项目实战

> 每一条均以本项目真实代码为佐证，理论 + 实现双线对照。

---

## 一、什么是 AI Agent？和普通 LLM 调用有什么本质区别？

**核心定义**：Agent = LLM + 感知（输入） + 记忆（上下文） + 工具（行动） + 规划（循环决策）。

**本质区别**：

| 维度 | 普通LLM调用 | AI Agent |
|------|------------|----------|
| 执行模式 | 单轮：prompt→response | 多轮循环：think→act→observe→repeat |
| 工具使用 | 无（纯文本生成） | LLM 自主决定调用哪些工具、传什么参数 |
| 状态管理 | 无状态 | 维护 messageList、currentStep、AgentState |
| 终止条件 | 生成结束即终止 | LLM 主动调用 TerminateTool / 达到 maxSteps |
| 输出方式 | 一次性返回 | SSE 逐步推送（thinking→tool_call→tool_result→answer） |

**项目代码佐证**：
- `BaseAgent` 维护 `messageList`（记忆）、`currentStep`（步骤）、`state`（状态）、`maxSteps`（终止条件）
- `ToolCallAgent.thinkForStream()` 调用 LLM 决定是否使用工具，`actForStream()` 执行工具
- 循环在 `YuManusAgent.runFlux()` 的 `for (int i = 0; i < maxSteps; i++)` 中实现

---

## 二、ReAct 模式是什么？为什么要用 ReAct？

**ReAct = Reasoning + Acting**，出自 Yao et al. 2022 论文。

**核心思想**：让 LLM 交替执行"思考"和"行动"，每一步：
1. **Reasoning**：LLM 分析当前状态，决定下一步做什么
2. **Acting**：调用工具获取新信息
3. **Observation**：工具返回结果，作为下一轮推理的输入

**为什么不用纯 Chain-of-Thought？**
- CoT 只推理不行动，无法获取外部信息
- ReAct 让 LLM "想清楚了再干"，比 Reflexion 等纯试错方案更 token 高效

**为什么不用硬编码流程（如 LangChain 的 SequentialChain）？**
- 硬编码流程：固定步骤，无法适应简单/复杂任务的不同需求
- ReAct：LLM 自主规划步骤数——简单问题 1-2 步，复杂任务 10+ 步

**项目代码佐证**：
```java
// ReActAgent.java — 定义 think/act 抽象方法
public abstract boolean think();  // 推理：LLM 决定是否需要调用工具
public abstract String act();     // 行动：执行工具并返回结果

// step() = think + act 一次循环
public String step() {
    boolean shouldAct = think();
    if (!shouldAct) return "思考完成 - 无需行动";
    return act();
}
```

---

## 三、Spring AI 的 @Tool 注解是怎么工作的？

**机制拆解**：

1. **注册阶段**：`@Component` + `@Tool` 标注的方法 → Spring AI 扫描 → 生成 `ToolCallback` 对象（含方法签名、参数 schema、description）
2. **注入阶段**：`ToolCallbacks.from(bean)` 将 Spring Bean 的 @Tool 方法转为 `ToolCallback[]`
3. **调用阶段**：LLM 返回 ToolCall → `ToolCallingManager.executeToolCalls()` → 反射调用 Java 方法 → 返回结果

**关键代码**：
```java
// PdfParseSkill.java — @Tool 暴露给 Agent
@Component
public class PdfParseSkill {
    @Tool(description = "Extract plain text from a PDF file...")
    public String parsePdfText(@ToolParam(description = "...") String filePath) {
        // PDFBox 解析逻辑
    }
}

// AcademicConfig.java — 注册为 Agent 工具
ToolCallback[] academicTools = ToolCallbacks.from(
    pdfParseSkill,          // @Tool: parsePdfText
    pdfVectorStoreSkill,    // @Tool: storePdfToVector
    knowledgeBaseSearchTool,// @Tool: searchKnowledgeBase
    paperSearchTool,        // @Tool: searchPapers
    ...
);
```

**@Tool vs MCP 的区别**：

| 维度 | @Tool（进程内） | MCP（独立进程） |
|------|----------------|----------------|
| 部署 | 同 JVM，零开销 | 需启动子进程 |
| 延迟 | 方法调用级 | JSON-RPC stdin/stdout |
| 共享状态 | 可注入 Spring Bean（WorkspaceConfig等） | 隔离进程，需序列化传递 |
| 独立迭代 | 改代码需重新部署 | MCP Server 独立更新 |
| 适用场景 | 需要共享应用状态（文件路径、数据库连接） | 通用能力（搜索、地图等第三方服务） |

---

## 四、为什么要禁用 Spring AI 内置工具执行（internalToolExecutionEnabled=false）？

**Spring AI 默认行为**：LLM 返回 ToolCall → 框架自动执行 → 自动把结果拼回消息 → 再次调用 LLM → 循环直到无 ToolCall。

**禁用原因**：

1. **SSE 事件推送**：自动执行时无法在 think/act 之间插入 SSE 事件（thinking、tool_call、tool_result）
2. **步骤控制**：自动循环无法感知 maxSteps、cancelled 标志
3. **结果格式化**：自动执行无法调用 `ToolResultFormatter.formatSummary()` 生成用户可读摘要
4. **错误恢复**：自动循环异常直接抛出，无法走 `extractRecoveryContent()` 降级逻辑

**项目代码佐证**：
```java
// ToolCallAgent 构造函数
this.chatOptions = DashScopeChatOptions.builder()
    .withInternalToolExecutionEnabled(false)  // ★ 禁用自动执行
    .build();

// thinkForStream() — 手动调用 LLM，解析 ToolCall
ChatResponse chatResponse = getChatClient().prompt(prompt)
    .system(getSystemPrompt())
    .toolCallbacks(availableTools)
    .call().chatResponse();

// actForStream() — 手动执行工具，推送 SSE 事件
ToolExecutionResult result = toolCallingManager.executeToolCalls(prompt, toolCallChatResponse);
emitSinkEvent(sink, EVENT_TOOL_RESULT, summary, stepNumber, toolName, rawResult);
```

---

## 五、nextStepPrompt 驱动 Agent 循环的机制是什么？

**问题**：LLM 本质是无状态的，每轮调用看到的只有 messageList 中的历史消息。如何让 LLM 知道"你现在该做什么"？

**解决方案**：每次 `thinkForStream()` 开头，向 messageList 注入一条 `UserMessage(nextStepPrompt)`，内容是 Agent 的行为指南。

**不同 Agent 的 nextStepPrompt 设计**：

| Agent | nextStepPrompt 核心规则 | 设计意图 |
|-------|----------------------|---------|
| AcademicResearcher | 列出9种工具选项+使用时机，强调"不要宣布而不执行" | 学术任务步骤多，需要明确指引 |
| CodeCraftsman | "CRITICAL RULES: ALWAYS call a tool, NEVER just describe" | LLM 容易"说而不做"，强制约束 |
| YuManus | 简洁引导"provide clear response, use doTerminate when done" | 通用场景简单，约束弱 |

**执行流程**：
```
Step 1: messageList = [SystemPrompt, UserMessage(用户问题), UserMessage(nextStepPrompt)]
        → LLM 返回 ToolCall → act → tool result 加入 messageList

Step 2: messageList = [SystemPrompt, UserMessage(问题), UserMessage(nextStep1), 
                       AssistantMessage(toolCall), ToolResponseMessage(result),
                       UserMessage(nextStepPrompt)]  // ★ 再次注入
        → LLM 看到累积历史+引导提示，决定下一步
```

**项目代码佐证**：
```java
// ToolCallAgent.thinkForStream()
if (StrUtil.isNotBlank(getNextStepPrompt())) {
    UserMessage userMessage = new UserMessage(getNextStepPrompt());
    getMessageList().add(userMessage);  // ★ 每轮注入
}
```

**缺点**：每步消耗 ~400 tokens 的引导词；LLM 偶尔不遵守约束（如 CodeCraftsman 的"CRITICAL RULES"）。

---

## 六、Per-Request 创建 Agent 实例 vs 单例，为什么？

**单例问题**：
- `messageList` 共享 → 多用户请求互相污染
- `state` 共享 → 用户A的 IDLE 状态被用户B改为 RUNNING
- `currentStep` 共享 → 步骤计数错乱

**Per-Request 方案**：
- 每次请求 `new AcademicResearcherAgent(...)` → 独立 messageList、state、currentStep
- 请求结束 → 实例被 GC 回收 → 无状态残留

**项目代码佐证**：
```java
// RouterAgentController.routeToAcademicResearcher()
AcademicResearcherAgent agent = academicConfigProvider.getObject()
    .createAcademicResearcherAgent(tools, chatModel, systemPrompt);  // 每次新建

// YuManusAgent 也一样
YuManusAgent agent = new YuManusAgent(tools, chatModel, temperature, maxSteps);
```

**代价**：每次创建实例都初始化 ChatClient、ToolCallingManager — 但这些是轻量对象（无IO），开销可忽略。

---

## 七、SSE 流式输出为什么用 Flux.create + boundedElastic？

**Flux.create 的作用**：将命令式代码（for 循环 + 阻塞 LLM 调用）包装成响应式流。

**boundedElastic 的作用**：将阻塞操作调度到弹性线程池，释放 subscriber 线程。

**为什么不能用 SseEmitter？**
- SseEmitter 是 Servlet 阻塞模型，一个连接占一个 Tomcat 线程（默认200个）
- 多用户并发 → 线程耗尽 → 服务不可用
- Flux 是响应式模型，少量线程即可处理大量长连接

**为什么不能用 `Flux.generate`？**
- `generate` 是同步单次生产，无法在一个"tick"中推送多条事件（think + tool_call + tool_result）
- `create` + `FluxSink` 可以在任意位置 `sink.next()` 推送

**事件推送时序**：
```
[sink.next(thinking)] → [LLM阻塞调用] → [sink.next(tool_call)] 
→ [工具执行] → [sink.next(tool_result)] → [sink.next(step)] → 下一轮
```

**项目代码佐证**：
```java
// YuManusAgent.runFlux()
return Flux.create(sink -> {
    Schedulers.boundedElastic().schedule(() -> {
        for (int i = 0; i < maxSteps; i++) {
            emitSinkEvent(sink, EVENT_STEP, ...);
            shouldAct = thinkForStream(sink, stepNumber);  // 推 thinking + tool_call
            actForStream(sink, stepNumber);                 // 推 tool_result
        }
        emitSinkEvent(sink, EVENT_ANSWER, finalAnswer, ...);  // 最终答案
        sink.complete();
    });
});
```

---

## 八、Agent 意图路由是怎么实现的？为什么不硬编码关键词匹配？

**方案**：调用 LLM 做意图分类，输出固定标签（code/academic/love/code+academic/general）。

**为什么不硬编码关键词？**
- "帮我生成PDF报告" → 应该是 academic，但包含"PDF"容易被误判为 code
- "搜索论文并实现算法" → 应该是 code+academic，关键词匹配无法识别复合意图
- LLM 有语义理解能力，能区分"生成PDF学术报告"（academic）vs"用Python处理PDF文件"（code）

**路由策略**：
1. 用户输入截取前200字（控制 token 消耗）
2. 60行 system prompt 定义5类意图规则
3. **academic 优先于 code**：防止"生成PDF报告"被误判为 code
4. 异常兜底：LLM 调用失败 → 返回 "general"

**项目代码佐证**：
```java
// AgentRouter.route()
String result = ChatClient.builder(chatModel).build()
    .prompt().system(ROUTER_PROMPT).user(truncatedInput).call().content();

// academic 优先于 code 检查
if (tag.contains("code+academic") || ...) return "code+academic";
if (tag.contains("academic")) return "academic";  // ★ 先检查 academic
if (tag.contains("love")) return "love";
if (tag.contains("code")) return "code";          // code 后检查
```

---

## 九、多 Agent 协作如何实现？串行 vs 并行？

**当前方案：串行编排**（学术研究员 → 代码工匠）

**实现机制**：
1. 阶段1：学术研究员完整执行，收集全部 answer
2. 中间：插入 handoff 事件（前端展示"切换到代码工匠"）
3. 阶段2：将用户问题 + 学术输出合并，传给代码工匠
4. 关键：**过滤阶段1的 done 事件**——前端收到 done 会关闭 EventSource，导致阶段2事件丢失

**为什么不用并行？**
- 学术输出是代码工匠的输入 → 存在数据依赖，无法并行
- 如果两个 Agent 无依赖（如同时搜索两个数据库），可以用 `Flux.merge` 并行

**项目代码佐证**：
```java
// AgentOrchestrator.collaborateAcademicThenCode()
Flux<ServerSentEvent<String>> academicFlux = academicAgent.runFlux(academicPrompt)
    .filter(data -> !data.contains("\"type\":\"done\""))  // ★ 过滤 done
    .map(data -> addAgentSource(data, "academic_researcher"));

Flux<ServerSentEvent<String>> handoffFlux = Flux.just(/* handoff event */);

Flux<ServerSentEvent<String>> codeFlux = Flux.defer(() -> {
    String codePrompt = buildCodePrompt(userMessage, academicFullResponse.toString());
    return codeAgent.runFlux(codePrompt).map(data -> addAgentSource(data, "code_craftsman"));
});

return Flux.concat(academicFlux, handoffFlux, codeFlux);  // 串行拼接
```

---

## 十、RAG（检索增强生成）的完整流程是什么？

**RAG = Retrieval-Augmented Generation**，让 LLM 基于外部知识回答问题，而非仅靠训练数据。

**本项目 RAG 流程**：

```
用户上传PDF → PDFBox提取文本 → TokenTextSplitter切片 → DashScope Embedding → PGVector入库
                                                                         ↓
用户提问 → KnowledgeBaseSearchTool → PGVector余弦检索(top5) → 检索结果注入messageList → LLM综合回答
```

**两个向量库的设计**：

| 向量表 | 用途 | 隔离策略 | 数据来源 |
|--------|------|---------|---------|
| love_app_vectors | 恋爱大师全局知识 | 无隔离（共享） | classpath:document/*.md |
| academic_vectors | 学术研究知识 | sessionId 隔离 | PDF上传 + 论文搜索缓存 |

**sessionId 隔离**：通过 `FilterExpressionBuilder.eq("sessionId", sessionId)` 实现，PGVector 查询时追加 `metadata->>'sessionId' = ?` 过滤条件。

**项目代码佐证**：
```java
// AcademicKnowledgeBase.search() — sessionId 过滤
FilterExpressionBuilder filterBuilder = new FilterExpressionBuilder();
requestBuilder.filterExpression(filterBuilder.eq("sessionId", sessionId.trim()).build());

// PdfVectorStoreSkill.storePdfToVector() — 切片入库
TokenTextSplitter splitter = new TokenTextSplitter(800, 120, 10, 5000, true);
List<Document> chunks = splitter.apply(List.of(document));
academicKnowledgeBase.deleteBySourceAndSession(sourceName, sessionId);  // 幂等
academicKnowledgeBase.addDocuments(chunks);
```

---

## 十一、Embedding 向量检索的原理和关键参数？

**原理**：
1. 文本 → Embedding Model → 高维向量（1536维）
2. 查询 → 同样转成1536维向量
3. 计算查询向量与所有文档向量的余弦相似度
4. 返回 TopK 最相似的文档

**关键参数**：
- `topK`：返回最相似的K个结果（本项目默认5）
- `similarityThreshold`：相似度阈值，低于此值的结果被丢弃
- `dimensions`：向量维度，必须与 Embedding Model 输出一致（text-embedding-v2 = 1536）
- `distanceType`：距离度量，PGVector 支持 cosine/inner_product/l2（本项目用 COSINE_DISTANCE）

**为什么不用 text-embedding-v3？**
- v3 最大1024维，与现有1536维表不兼容
- 切换需要重建全量表 + 重新 Embedding 所有文档

**HNSW 索引**：
- PGVector 的 HNSW（Hierarchical Navigable Small World）索引提供近似最近邻搜索
- 万级数据延迟 <10ms，百万级需要调参或换专用向量库

---

## 十二、MCP（Model Context Protocol）是什么？stdio 模式如何工作？

**MCP 定义**：Anthropic 提出的标准化协议，让 AI 应用与外部工具通信。类似 USB-C 协议——统一接口，不同设备即插即用。

**stdio 传输模式**：
```
Spring AI App ←stdin/stdout→ MCP Server 子进程
                (JSON-RPC 2.0)
```

**工作流程**：
1. Spring AI 根据 yml 配置启动子进程：`npx -y @amap/amap-mcp-server@0.0.8`
2. 子进程启动后，Spring AI 通过 stdin 发送 JSON-RPC 请求：`{"method":"tools/list"}`
3. 子进程通过 stdout 返回可用工具列表
4. Agent 调用工具时，Spring AI 发送 `{"method":"tools/call","params":{"name":"amap-maps_weather","arguments":{...}}}`
5. 子进程内部调用高德 API，返回结果通过 stdout 回传

**ObjectProvider 容错**：
- MCP Server 不可用 → `getIfAvailable()` 返回 null → 应用正常启动，只是没有地图工具
- 为什么用 ObjectProvider？因为 `ToolCallbackProvider[]` 无法被 CGLIB 代理（Spring 代理要求）

**项目代码佐证**：
```yaml
# application.yml
spring.ai.mcp.client.stdio.connections.amap-maps:
  command: ${MCP_NPX_CMD:npx.cmd}
  args: [-y, "@amap/amap-maps-mcp-server@0.0.8"]
  env:
    AMAP_MAPS_API_KEY: ${AMAP_MAPS_API_KEY:}
```

```java
// AgentOrchestrator.buildYuManusTools()
ToolCallbackProvider mcpProvider = mcpToolCallbackProviderProvider.getIfAvailable();
if (mcpProvider != null) {
    for (ToolCallback tool : mcpProvider.getToolCallbacks()) {
        if (isAmapTool(tool.getToolDefinition().name())) {
            tools.add(tool);  // 仅加载 amap 工具
        }
    }
}
```

---

## 十三、ToolResultFormatter 统一格式化解决了什么问题？

**问题**：工具返回的原始数据格式各异（JSON/纯文本/错误信息），直接推给前端用户体验差。

**解决方案**：集中 switch-case 格式化，统一输出中文摘要 + emoji 标识。

**双重功能**：
1. **formatSummary()**：原始数据 → 用户可读摘要（如 `"📚检索论文｜命中 5 篇"`）
2. **sanitizeToolCallArgs()**：工具调用参数中的 `filePath` 脱敏（`D:/workspace/...` → `test.pdf`）

**为什么不放在每个工具内部？**
- 工具返回的是结构化数据（供 Agent 理解），Formatter 生成的是展示摘要（供用户阅读）
- 关注点分离：工具关注正确性，Formatter 关注可读性

**项目代码佐证**：
```java
// ToolCallAgent.actForStream()
String summary = ToolResultFormatter.formatSummary(response.name(), rawResult);
emitSinkEvent(sink, EVENT_TOOL_RESULT, summary, stepNumber, response.name(), rawResult);
//                                           ↑ 用户看到的摘要     ↑ 折叠展开的原始数据
```

---

## 十四、Agent 的错误恢复机制是什么？

**问题**：LLM 调用可能失败（400错误、token超限、模型过载），如何保证 Agent 不直接崩溃？

**恢复策略**：`extractRecoveryContent()` — 从 messageList 中找最后一条有效 AssistantMessage，作为降级输出。

**三种错误场景**：

| 场景 | 处理方式 |
|------|---------|
| think 阶段 LLM 报错 | extractRecoveryContent 降级 + SecurityErrorSanitizer 脱敏 |
| act 阶段工具执行失败 | 工具自身返回 Error: 前缀字符串（不抛异常） |
| Agent 循环整体异常 | state=ERROR + 推送 error 事件 + sink.complete() |

**项目代码佐证**：
```java
// ToolCallAgent.thinkForStream() catch 块
catch (Exception e) {
    String recoveryContent = extractRecoveryContent();
    if (StrUtil.isNotBlank(recoveryContent)) {
        getMessageList().add(new AssistantMessage(recoveryContent));  // 降级输出
    } else {
        getMessageList().add(new AssistantMessage("处理时遇到了错误：" + sanitized));
    }
    return false;  // 不再执行工具，进入 getFinalAnswer 阶段
}
```

---

## 十五、Agent 取消机制（cancelled volatile）如何实现？

**设计**：`volatile boolean cancelled` — 前端点击"停止"按钮 → SSE 连接断开 → `doOnCancel` 回调 → 设置 `cancelled=true`

**为什么用 volatile？**
- `doOnCancel` 在 subscriber 线程执行
- ReAct 循环在 boundedElastic 线程执行
- volatile 保证跨线程可见性（happens-before 语义）

**检查时机**：
1. 每轮循环开头：`if (isCancelled()) break;`
2. think 之后：`if (isCancelled()) break;`
3. act 之后：自然进入下一轮循环开头

**项目代码佐证**：
```java
// BaseAgent
private volatile boolean cancelled = false;

// YuManusAgent.runFlux() — doOnCancel 设置标志
.doOnCancel(() -> agent.setCancelled(true));

// ReAct 循环中检查
for (int i = 0; i < maxSteps && !isCancelled(); i++) {
    if (isCancelled()) break;    // 循环开头
    shouldAct = thinkForStream(...);
    if (isCancelled()) break;    // think 之后
    actForStream(...);
}
```

---

## 十六、会话记忆（Chat Memory）如何实现？

**三层记忆架构**：

| 层级 | 实现 | 生命周期 |
|------|------|---------|
| 短期记忆 | Agent.messageList | 单次请求 |
| 跨轮记忆 | session_message 表 + loadHistoryMessages() | 同一会话 |
| 恋爱大师专用 | PostgresChatMemoryRepository (20条窗口) | 同一会话 |

**跨轮记忆加载**：
1. 请求到达 → 从 session_message 读取历史消息
2. 只加载 role=user/assistant 且 event_type=answer 的消息
3. 转为 `UserMessage` / `AssistantMessage` 注入 Agent.messageList
4. LLM 看到历史上下文，实现"记住之前聊过什么"

**为什么只加载 answer 类型？**
- thinking/tool_call/tool_result 是中间过程，对跨轮记忆无价值
- 只加载 answer → 减少 token 消耗，避免历史消息过长

**项目代码佐证**：
```java
// AgentOrchestrator.loadHistoryMessages()
if ("assistant".equals(role) && !"answer".equals(eventType)) continue;  // 跳过中间过程
Message msg = "user".equals(role) ? new UserMessage(content) : new AssistantMessage(content);
agent.getMessageList().add(msg);
```

---

## 十七、Prompt Engineering 在 Agent 中的关键应用？

**1. System Prompt — 定义角色和行为边界**
- AcademicResearcher：`BILINGUAL_ENFORCEMENT`（中英对照硬约束）+ 专业 system prompt
- CodeCraftsman：编码专用 prompt + 沙箱降级指引
- YuManus：简洁通用 + 高德地图使用说明

**2. nextStepPrompt — 驱动循环的行为指南**
- 学术研究员：9种工具选项 + "不要宣布而不执行"自检规则
- 代码工匠："CRITICAL RULES: ALWAYS call a tool"（对抗 LLM 惰性）
- 通用助手：简洁引导

**3. AgentRouter 路由 Prompt — 60行硬编码规则**
- academic 优先于 code（防止"生成PDF报告"误判）
- code+academic 仅当用户明确要求"写代码+学术研究"时使用

**4. 协作 Prompt — 多 Agent 间传递结构化信息**
- `buildAcademicPrompt()`：强约束5部分结构（研究结论/技术发现/实现建议/推荐库/参考文献）
- `buildCodePrompt()`：强制工作流（writeFile→executeCode→降级处理）

---

## 十八、Token 消耗优化有哪些策略？

| 策略 | 实现 | 节省量 |
|------|------|--------|
| 历史消息只加载 answer | `event_type=answer` 过滤 | 每轮省 ~60% 历史token |
| 路由截取前200字 | `userInput.substring(0, 200)` | 每次路由省 ~80% token |
| nextStepPrompt 每轮注入 | ~400 tokens/轮 | 无法省（必要的引导） |
| PDF文本50K截断 | `cleanedText.substring(0, 50000)` | 防止超大PDF打爆上下文 |
| 向量文档150K截断 | `MAX_DOCUMENT_CHARS=150000` | 同上 |
| MessageChatMemoryAdvisor 20条窗口 | LoveApp 专用 | 防止对话历史无限增长 |

---

## 十九、Agent 安全防护有哪几层？

| 层级 | 防护措施 | 代码位置 |
|------|---------|---------|
| 网络层 | CORS 白名单 + JWT 认证 | SecurityConfig |
| 限流层 | RateLimitFilter 30次/分钟 | RateLimitFilter |
| 代码执行层 | Docker沙箱 (--cap-drop=ALL --network=none) | CodeExecutionTool |
| 文件层 | 路径穿越防护 + workspace边界校验 | WorkspaceConfig/PdfParseSkill |
| 输出层 | ToolResultFormatter 路径脱敏 + SecurityErrorSanitizer | ToolResultFormatter |
| 用户隔离层 | userId 目录隔离 + session ownership 校验 | SessionController |
| 静态分析层 | SandboxSecurityPolicy 拦截危险 import | CodeExecutionTool |

---

## 二十、如果让你重新设计，你会改什么？

| 现状 | 改进方向 | 原因 |
|------|---------|------|
| 手动拼 JSON 事件 | 用 Jackson ObjectMapper 序列化 | 手动转义有遗漏风险（已用 `escapeJson` 兜底） |
| ToolResultFormatter switch-case | 策略模式 + 每个工具自注册 formatter | 违反 OCP，每加工具改 Formatter |
| answer 一次性推送 | 真正的流式 answer（token-by-token） | 当前 answer 等待 LLM 完整输出后才推送，延迟高 |
| nextStepPrompt 每轮注入 | 放入 system prompt 或用 Advisor | 每轮 ~400 tokens 累积消耗大 |
| AgentRouter 同步调用 | 异步 + 缓存常见意图 | 每次路由额外 ~1s 延迟 |
| 向量库 sessionId 过滤 | 换专用向量库（Milvus/Qdrant） | PGVector metadata 过滤无法走 HNSW 索引 |
