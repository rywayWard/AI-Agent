# 后端 API 接口设计

> 版本：1.0 | 日期：2026-08-13
> Context Path: `/api`
> 所有 SSE 接口遵循统一规范：流式输出 `text/event-stream`，以 `[DONE]` 标记结束

---

## 1. 现有接口（保留兼容）

| 方法 | 路径 | 说明 | 类型 |
|------|------|------|------|
| GET | `/ai/love_app/chat/sync` | 恋爱大师同步对话 | 同步 |
| GET | `/ai/love_app/chat/sse` | 恋爱大师流式对话 | SSE |
| GET | `/ai/love_app/chat/server_sent_event` | 恋爱大师SSE(ServerSentEvent) | SSE |
| GET | `/ai/love_app/chat/sse_emitter` | 恋爱大师SSE(SseEmitter) | SSE |
| GET | `/ai/manus/chat` | 超级智能体对话 | SSE |

---

## 2. 新增接口设计

### 2.1 代码工匠 Agent

| 方法 | 路径 | 说明 | 参数 |
|------|------|------|------|
| GET | `/ai/code-craftsman/chat` | 代码工匠流式对话 | `message` (必填) |

**SSE 数据格式**（ReAct Agent 模式）：

```
data: {"type":"thinking","content":"分析用户需求，准备调用工具..."}

data: {"type":"tool_call","tool":"file_read","args":"{\"path\":\"UserService.java\"}"}

data: {"type":"tool_result","tool":"file_read","result":"public class UserService {...}"}

data: {"type":"answer","content":"根据分析，UserService 存在以下问题..."}

data: {"type":"answer","content":"建议重构为以下结构..."}

data: [DONE]
```

**消息类型定义**：

| type | 含义 | 前端处理 |
|------|------|----------|
| `thinking` | Agent 思考过程 | 折叠显示在 ThinkingBlock |
| `tool_call` | 工具调用请求 | 折叠显示在 ThinkingBlock |
| `tool_result` | 工具调用结果 | 折叠显示在 ThinkingBlock |
| `answer` | 最终回答 | 正常显示在 MessageBubble |
| `error` | 错误信息 | 红色高亮显示 |

### 2.2 学术研究员 Agent

| 方法 | 路径 | 说明 | 参数 |
|------|------|------|------|
| GET | `/ai/scholar/chat` | 学术研究员流式对话 | `message` (必填) |

**SSE 数据格式**：同代码工匠，使用 ReAct Agent 模式，统一 JSON 格式。

### 2.3 统一 Agent 接口（可选，Phase 4 集成时实现）

| 方法 | 路径 | 说明 | 参数 |
|------|------|------|------|
| POST | `/ai/agent/chat` | 统一 Agent 对话入口 | Body: `{ agentType, message, chatId? }` |

> Phase 1-3 使用独立 GET 接口，Phase 4 统一为 POST 接口。

---

## 3. 后端 Controller 设计

### 3.1 新增 Controller

```
com.ry.ryaiagent.controller
├── AiController.java          # 现有（保留）
├── CodeCraftsmanController.java  # 【新增】代码工匠
└── ScholarController.java        # 【新增】学术研究员
```

### 3.2 CodeCraftsmanController.java 骨架

```java
@RestController
@RequestMapping("/ai/code-craftsman")
public class CodeCraftsmanController {

    @Resource
    private CodeCraftsmanAgent codeCraftsmanAgent;

    @GetMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chat(@RequestParam String message) {
        return codeCraftsmanAgent.runStream(message);
    }
}
```

### 3.3 ScholarController.java 骨架

```java
@RestController
@RequestMapping("/ai/scholar")
public class ScholarController {

    @Resource
    private ScholarAgent scholarAgent;

    @GetMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chat(@RequestParam String message) {
        return scholarAgent.runStream(message);
    }
}
```

---

## 4. SSE 响应格式规范

### 4.1 现有格式（YuManus / LoveApp）

- **YuManus**：直接发送纯文本字符串，无结构化
- **LoveApp**：直接发送纯文本字符串，无结构化

### 4.2 新增格式（CodeCraftsman / Scholar）

统一使用 JSON 格式，便于前端区分消息类型：

```json
{"type":"thinking","content":"..."}
{"type":"tool_call","tool":"...","args":"..."}
{"type":"tool_result","tool":"...","result":"..."}
{"type":"answer","content":"..."}
{"type":"error","content":"..."}
```

### 4.3 兼容策略

- Phase 1（前端改版）：前端同时支持**纯文本**和**JSON**两种 SSE 格式
- Phase 2-3（新 Agent）：新 Agent 使用 JSON 格式
- Phase 4（统一集成）：将 YuManus 也改为 JSON 格式输出

---

## 5. 后端包结构规划

```
com.ry.ryaiagent
├── agent/
│   ├── model/
│   │   ├── AgentState.java        # 现有
│   │   └── SseMessage.java        # 【新增】SSE 消息模型
│   ├── BaseAgent.java              # 现有
│   ├── ReActAgent.java             # 现有
│   ├── ToolCallAgent.java          # 现有
│   ├── YuManus.java               # 现有
│   ├── CodeCraftsmanAgent.java     # 【新增】Phase 2
│   └── ScholarAgent.java           # 【新增】Phase 3
├── controller/
│   ├── AiController.java           # 现有
│   ├── CodeCraftsmanController.java # 【新增】Phase 2
│   └── ScholarController.java      # 【新增】Phase 3
├── tools/
│   ├── FileOperationTool.java      # 现有
│   ├── WebScrapingTool.java        # 现有
│   ├── TerminalOperationTool.java   # 现有
│   ├── ResourceDownloadTool.java    # 现有
│   ├── PDFGenerationTool.java      # 现有
│   ├── TerminateTool.java          # 现有
│   ├── ToolRegistration.java       # 现有
│   ├── CodeAnalysisTool.java       # 【新增】Phase 2
│   ├── ArxivSearchTool.java        # 【新增】Phase 3
│   └── PaperSummaryTool.java       # 【新增】Phase 3
├── app/
│   └── LoveApp.java                # 现有
├── advisor/
│   └── ...                         # 现有
├── rag/
│   └── ...                         # 现有
├── config/
│   └── CorsConfig.java             # 现有
├── chatmemory/
│   └── ...                         # 现有
└── constant/
    └── ...                         # 现有
```

---

## 6. SSE 消息模型（新增）

```java
// 【新增】com.ry.ryaiagent.agent.model.SseMessage
@Data
@AllArgsConstructor
@NoArgsConstructor
public class SseMessage {
    /** 消息类型: thinking / tool_call / tool_result / answer / error */
    private String type;
    /** 消息内容 */
    private String content;
    /** 工具名称（type=tool_call/tool_result 时） */
    private String tool;
    /** 工具参数（type=tool_call 时） */
    private String args;
    /** 工具结果（type=tool_result 时） */
    private String result;
}
```

---

## 7. CORS 配置更新

现有 `CorsConfig.java` 已允许跨域，Phase 1 无需修改。Phase 4 部署时按需调整。
