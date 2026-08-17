# Phase 5 — 产品化升级任务书

> 写给下一个完全没有上下文的新会话  
> 项目根目录：`D:\WorkBuddy\ry-ai-agent`  
> 详细项目背景请先读 `HANDOFF.md`

---

## 总览：5 个功能模块

| # | 功能 | 优先级 | 预估工作量 | 核心价值 |
|---|------|--------|-----------|---------|
| 1 | 会话持久化 | P0 | 2天 | 没有这个产品不可用 |
| 2 | Agent 思考过程可视化 | P0 | 1天 | 直接决定用户留存 |
| 3 | 路由 Agent（智能入口） | P1 | 1.5天 | 降低使用门槛 |
| 4 | 多 Agent 协作 | P1 | 2天 | 解决跨领域问题 |
| 5 | 对话记忆持久化 | P2 | 1.5天 | 提升对话连贯性 |

**建议实施顺序**：1 → 2 → 3 → 5 → 4

---

## 功能一：会话持久化

### 现状
- 刷新页面，所有对话消失
- 关闭浏览器，历史记录全丢
- 没有会话列表，无法回顾之前聊过什么

### 目标效果
- 左侧显示历史会话列表，点击可恢复完整对话
- 新建会话、删除会话、重命名会话
- 跨刷新、跨浏览器重启，对话不丢失
- 每个 Agent 类型有独立的会话历史

### 数据库表（已建好，Flyway V1）

`agent_session` 表和 `session_message` 表已在 `src/main/resources/db/migration/V1__init_schema.sql` 中创建，字段如下：

```sql
-- agent_session: id, session_id, agent_type, title, created_at, updated_at, is_deleted
-- session_message: id, session_id, agent_type, role, content, tool_name, tool_args, tool_result, step_number, event_type, token_count, created_at, is_deleted
```

### 后端需要实现

#### 1. SessionController（新建）

路径：`com.ry.ryaiagent.controller.SessionController.java`

```
GET    /api/session/list?agentType=xxx    — 获取会话列表（按 agent_type 过滤）
GET    /api/session/{sessionId}/messages  — 获取某个会话的所有消息
POST   /api/session/create                — 创建新会话（返回 sessionId）
PUT    /api/session/{sessionId}/title     — 修改会话标题
DELETE /api/session/{sessionId}           — 软删除会话
```

#### 2. SessionService（新建）

路径：`com.ry.ryaiagent.service.SessionService.java`

- 用 JdbcTemplate 直接操作 `agent_session` 和 `session_message` 表
- 不需要 JPA/MyBatis，项目当前没有 ORM 框架
- 关键方法：
  - `listSessions(agentType)` — 按 agent_type + is_deleted=false 查询
  - `getSessionMessages(sessionId)` — 按 session_id + created_at ASC 排序
  - `createSession(sessionId, agentType, title)` — INSERT
  - `saveMessage(sessionId, agentType, role, content, eventType)` — INSERT
  - `updateTitle(sessionId, title)` — UPDATE
  - `deleteSession(sessionId)` — UPDATE is_deleted=true

#### 3. 修改现有 Controller — 消息落库

- **AgentController**：在 `chatWithCodeCraftsmanSse()` 和 `chatWithAcademicResearcherSse()` 中，subscribe SSE 流时，将每条消息写入 `session_message`
- **AiController**：在 `doChatWithLoveAppSSE()` 中，同理落库
- 关键：用户消息在发送时落库，AI 回复在 SSE 流结束时落库（不要每 token 写一次，太频繁）

### 前端需要实现

#### 1. 左侧会话列表（改造 Sidebar.vue）

```
┌──────────────────┐
│ 📝 恋爱大师       │ ← Agent 类型标题
│ ├ 💬 最近的一次聊天 │ ← 会话列表项
│ ├ 💬 女朋友不理我  │
│ └ 💬 如何表白      │
│                   │
│ ⚙ 代码工匠       │
│ ├ 💬 快排算法     │
│ └ 💬 爬虫脚本     │
│                   │
│ + 新建对话         │ ← 底部按钮
└──────────────────┘
```

- 点击会话项 → 加载历史消息 → 恢复到 ChatWindow
- 右键会话项 → 重命名 / 删除
- 新建对话 → 生成新 sessionId → 切换到空聊天界面

#### 2. 修改 ChatView.vue

- `messages` 数组初始从 `/api/session/{sessionId}/messages` 加载
- 切换会话时，先保存当前会话，再加载新会话
- 新消息时，自动调 `/api/session/{sessionId}/title` 更新标题（取首条消息前 20 字）

### 关键文件

- 后端：`src/main/java/com/ry/ryaiagent/controller/AgentController.java`（改）
- 后端：`src/main/java/com/ry/ryaiagent/controller/AiController.java`（改）
- 后端：`src/main/java/com/ry/ryaiagent/controller/SessionController.java`（新建）
- 后端：`src/main/java/com/ry/ryaiagent/service/SessionService.java`（新建）
- 前端：`ry-ai-agent-frontend/src/views/ChatView.vue`（改）
- 前端：`ry-ai-agent-frontend/src/components/Sidebar.vue`（改）
- 前端：`ry-ai-agent-frontend/src/api/index.js`（改，加 session API）

---

## 功能二：Agent 思考过程可视化

### 现状
- 用户发消息后等 5-30 秒，只看到一个转圈
- 不知道 Agent 在做什么（检索知识库？搜索论文？执行代码？）
- Agent 的工具调用过程只记录在后端日志，前端看不到

### 目标效果

```
用户：Transformer 的注意力机制是什么原理？

🔍 正在检索本地知识库...（0.3s）
📚 本地找到 3 篇相关论文
🌐 正在搜索 arXiv...（1.2s）
📑 找到 5 篇新论文
✍️ 正在生成回答...

学术研究员：根据论文检索结果...
```

### 后端实现

#### SSE 事件类型扩展

当前代码工匠和学术研究员的 SSE 事件已经是 JSON 格式，包含 `type` 字段。需要扩展的事件类型：

| type | 含义 | 示例 |
|------|------|------|
| `thinking` | Agent 正在思考 | `{"type":"thinking","content":"正在检索本地知识库..."}` |
| `tool_call` | Agent 调用工具 | `{"type":"tool_call","content":"searchKnowledgeBase","args":{"query":"transformer"}}` |
| `tool_result` | 工具返回结果 | `{"type":"tool_result","content":"找到 3 篇相关论文"}` |
| `step` | 步骤信息 | `{"type":"step","content":"Step 1/15","step":1}` |
| `answer` | 最终回答 | `{"type":"answer","content":"根据论文检索结果..."}` |
| `done` | 完成 | `{"type":"done","content":""}` |
| `error` | 错误 | `{"type":"error","content":"连接超时"}` |

#### 修改 ToolCallAgent.java

在 `think()` 方法中，发送 `thinking` 和 `tool_call` 事件：
```java
// 在 think() 中，调用 LLM 之前发送 thinking 事件
emitEvent("thinking", "正在分析问题...");

// 在 think() 中，获取工具列表后发送 tool_call 事件
for (ToolCall toolCall : toolCallList) {
    emitEvent("tool_call", toolCall.name(), toolCall.arguments());
}
```

在 `act()` 方法中，发送 `tool_result` 事件：
```java
// 在 act() 中，工具执行完毕后发送 tool_result 事件
emitEvent("tool_result", results);
```

#### 修改 BaseAgent.java 的 runFlux()

当前 CodeCraftsmanAgent 和 AcademicResearcherAgent 的 `runFlux()` 方法返回 `Flux<String>`。需要在每个步骤的关键节点推送事件。

**关键**：Flux 是惰性的，需要用 `Flux.create()` 或 `FluxSink` 来手动推送事件：

```java
public Flux<String> runFlux(String userPrompt) {
    return Flux.create(sink -> {
        // 发送 thinking 事件
        sink.next(jsonEvent("thinking", "正在分析问题..."));
        // 执行步骤...
        for (int i = 0; i < maxSteps; i++) {
            sink.next(jsonEvent("step", "Step " + (i+1) + "/" + maxSteps));
            boolean shouldAct = think();
            if (shouldAct) {
                sink.next(jsonEvent("tool_call", "正在执行工具..."));
                String result = act();
                sink.next(jsonEvent("tool_result", result));
            }
        }
        sink.next(jsonEvent("answer", finalAnswer));
        sink.next(jsonEvent("done", ""));
        sink.complete();
    });
}
```

### 前端实现

#### 修改 ChatWindow.vue

- 对 `isJson: true` 的 Agent（代码工匠、学术研究员），解析 SSE 事件中的 `type` 字段
- 不同 type 渲染不同样式：
  - `thinking` → 灰色小字 + 旋转图标
  - `tool_call` → 蓝色标签 + 工具名
  - `tool_result` → 绿色标签 + 简短摘要
  - `answer` → 正常 Markdown 渲染
  - `step` → 右上角步骤指示器
- 恋爱大师的 `isJson: false`，保持现有的纯文本流式渲染

#### 思考过程 UI 组件

```
┌─────────────────────────────────────┐
│ 🔍 Step 1/15                        │
│ ┌─ 正在检索本地知识库... ──────────┐ │
│ │  query: "transformer attention"  │ │
│ └──────────────────────────────────┘ │
│ 📚 找到 3 篇相关论文                  │
│ ┌─ 正在搜索 arXiv... ─────────────┐ │
│ │  query: "attention mechanism"    │ │
│ └──────────────────────────────────┘ │
│ 📑 找到 5 篇新论文                    │
│ ─────────────────────────────────── │
│ 学术研究员：根据论文检索结果...        │ ← 正常回答
└─────────────────────────────────────┘
```

### 关键文件

- 后端：`src/main/java/com/ry/ryaiagent/agent/BaseAgent.java`（改 runFlux）
- 后端：`src/main/java/com/ry/ryaiagent/agent/ToolCallAgent.java`（改 think/act 发事件）
- 后端：`src/main/java/com/ry/ryaiagent/agent/code/CodeCraftsmanAgent.java`（改 runFlux 实现）
- 后端：`src/main/java/com/ry/ryaiagent/agent/academic/AcademicResearcherAgent.java`（改 runFlux 实现）
- 前端：`ry-ai-agent-frontend/src/components/chat/ChatWindow.vue`（改事件渲染）
- 前端：`ry-ai-agent-frontend/src/views/ChatView.vue`（改 SSE 解析逻辑）

---

## 功能三：路由 Agent（智能入口）

### 现状
- 用户必须手动选择 4 个智能体之一
- 选错了就得不到专业回答
- YuManus 超级智能体是"万能助手"，没有专业领域知识，回答质量差

### 目标效果
- 前端新增一个「智能助手」入口，默认选中
- 用户直接说话，系统自动路由到最合适的专家
- 专家回答会标注来源，如「由代码工匠回答」
- 原来的 4 个专家入口保留（给想直接问专家的用户）

### 后端实现

#### 1. 新建 AgentRouter（路由器）

路径：`com.ry.ryaiagent.agent.router.AgentRouter.java`

核心逻辑：用一次轻量 LLM 调用识别用户意图，返回路由目标：

```java
@Component
public class AgentRouter {

    private final ChatClient chatClient;

    // 路由 Prompt：让 LLM 只返回一个标签
    private static final String ROUTER_PROMPT = """
        你是一个意图识别器。根据用户消息，判断应该交给哪个专家处理。
        只返回以下标签之一，不要返回其他内容：
        - code: 代码编写、调试、执行、编程相关
        - academic: 论文检索、学术研究、文献分析、PDF 报告
        - love: 恋爱、情感、关系、约会、婚姻问题
        - general: 其他通用问题
        
        用户消息：{message}
        """;

    public String route(String userMessage) {
        String result = chatClient.prompt()
            .user(ROUTER_PROMPT.replace("{message}", userMessage))
            .call()
            .content()
            .trim()
            .toLowerCase();
        // 兜底：如果返回的不是有效标签，默认 general
        if (!Set.of("code", "academic", "love", "general").contains(result)) {
            return "general";
        }
        return result;
    }
}
```

#### 2. 新建 RouterAgentController

路径：`com.ry.ryaiagent.controller.RouterAgentController.java`

```
GET /api/router/chat/sse?message=xxx  — 路由入口（SSE 流式）
```

核心逻辑：

```java
@GetMapping(value = "/router/chat/sse", produces = "text/event-stream;charset=UTF-8")
public Flux<ServerSentEvent<String>> routeChat(@RequestParam String message) {
    // 1. 意图识别
    String route = agentRouter.route(message);
    log.info("Router decision: {} -> {}", message.substring(0, Math.min(30, message.length())), route);

    // 2. 根据路由目标分发
    return switch (route) {
        case "code" -> codeCraftsmanChat(message);
        case "academic" -> academicResearcherChat(message);
        case "love" -> loveAppChat(message);
        default -> generalChat(message);
    };
}
```

#### 3. 修改 YuManus

- 保留 YuManus.java 作为 `general` 路由的兜底（简单问题直接用通用模型回答）
- 去掉它的"万能助手"定位，改为通用问答

#### 4. application.yml 新增配置

```yaml
app:
  router:
    enabled: true
    model: qwen-plus
    temperature: 0.0   # 路由判断用低温度，结果更确定
```

### 前端实现

#### 1. ChatView.vue 新增路由配置

```javascript
const agentConfig = {
  'smart-assistant': {     // 新增：智能助手入口
    label: '智能助手',
    icon: '✦',
    color: 'var(--agent-smart)',
    bgColor: 'var(--agent-smart-bg)',
    apiPath: '/api/router/chat/sse',
    useChatId: false,
    isJson: true,
  },
  'love-master': { ... },     // 保留
  'code-craftsman': { ... },  // 保留
  'scholar': { ... },         // 保留
}
```

#### 2. Sidebar.vue 改造

- 智能助手排在最上面，默认选中
- 其他 4 个专家入口折叠在「专家直通」分组下
- 视觉上区分：智能助手用大图标 + 高亮，专家入口用小图标

### 关键文件

- 后端：`src/main/java/com/ry/ryaiagent/agent/router/AgentRouter.java`（新建）
- 后端：`src/main/java/com/ry/ryaiagent/controller/RouterAgentController.java`（新建）
- 后端：`src/main/java/com/ry/ryaiagent/agent/YuManus.java`（改，降级为通用兜底）
- 后端：`src/main/resources/application.yml`（改，加 router 配置）
- 前端：`ry-ai-agent-frontend/src/views/ChatView.vue`（改，加 smart-assistant 配置）
- 前端：`ry-ai-agent-frontend/src/components/Sidebar.vue`（改，加智能助手入口）

---

## 功能四：多 Agent 协作

### 现状
- 用户问"帮我写一个论文检索的 Python 脚本"，代码工匠不懂论文，学术研究员不会写代码
- 跨领域问题没有任何一个 Agent 能独立完成

### 目标效果
```
用户：帮我写一个论文检索的 Python 脚本

🔍 识别为跨领域任务，启动协作模式
┌─ 学术研究员分析需求 ─────────────┐
│ 论文检索需要：arXiv API +         │
│ 关键词解析 + 结果解析             │
│ 推荐数据结构：Paper(title,        │
│ authors, abstract, citations)     │
└──────────────────────────────────┘
┌─ 代码工匠生成代码 ───────────────┐
│ import requests                   │
│ def search_papers(query):         │
│   ...                             │
│ ✅ 代码执行成功                   │
└──────────────────────────────────┘
📝 合并输出：需求分析 + 可执行代码
```

### 后端实现

#### 1. AgentRouter 增加协作路由

在 `AgentRouter` 中增加对跨领域问题的识别：

```java
// 路由标签扩展
// - code: 纯代码问题
// - academic: 纯学术问题
// - love: 纯恋爱问题
// - code+academic: 代码+学术协作
// - general: 通用
```

路由 Prompt 改为允许返回组合标签：

```
只返回以下标签之一：
- code: 纯代码编写/调试
- academic: 纯论文检索/学术分析
- love: 恋爱/情感问题
- code+academic: 需要代码+学术协作（如"写论文检索脚本"）
- general: 其他
```

#### 2. AgentOrchestrator（协作编排器）

路径：`com.ry.ryaiagent.agent.router.AgentOrchestrator.java`

核心逻辑：

```java
public Flux<String> collaborate(String userMessage, String[] agents) {
    // 1. 第一个 Agent 分析需求
    // 2. 将分析结果作为上下文传给第二个 Agent
    // 3. 合并输出
}
```

**具体实现**（以 code+academic 为例）：

```
1. 学术研究员：分析用户需求，输出技术方案（JSON）
2. 代码工匠：基于技术方案，生成代码并执行
3. 合并输出：技术方案 + 代码 + 执行结果
```

#### 3. RouterAgentController 增加协作分支

```java
case "code+academic" -> {
    // 1. 学术研究员分析
    Flux<String> analysis = academicResearcherChat("分析以下需求的技术方案：" + message);
    // 2. 代码工匠基于分析结果生成代码
    // 需要等学术研究员完成后再调用代码工匠
    // 使用 Flux.concat 或 Reactor 的 flatMapSequential
}
```

### 前端实现

- 协作模式的 SSE 事件中增加 `agent_source` 字段，标注当前回答来自哪个 Agent
- ChatWindow 渲染时，根据 `agent_source` 显示不同颜色/图标

### 关键文件

- 后端：`src/main/java/com/ry/ryaiagent/agent/router/AgentRouter.java`（改，加组合路由）
- 后端：`src/main/java/com/ry/ryaiagent/agent/router/AgentOrchestrator.java`（新建）
- 后端：`src/main/java/com/ry/ryaiagent/controller/RouterAgentController.java`（改，加协作分支）
- 前端：`ry-ai-agent-frontend/src/components/chat/ChatWindow.vue`（改，渲染 agent_source）

### 注意事项

- 这是 5 个功能中最复杂的，建议最后做
- 协作模式的关键难点是**上下文传递**：第一个 Agent 的输出如何结构化地传给第二个 Agent
- 建议先让第一个 Agent 输出 JSON 格式的技术方案，第二个 Agent 读取 JSON 再执行
- 避免让第一个 Agent 输出自然语言，第二个 Agent 理解不了

---

## 功能五：对话记忆持久化

### 现状
- LoveApp 用 InMemoryChatMemory（20 条），重启即丢失
- 代码工匠和学术研究员完全没有记忆（每次请求新建 Agent 实例，messageList 为空）
- 用户无法追问"它是什么"这类指代问题

### 目标效果
- 每个 Agent 维护独立的对话历史
- 用户问"Transformer 原理"后再问"它和 RNN 比呢"，Agent 能理解"它"指 Transformer
- 记忆持久化到 RDS，重启不丢失

### 后端实现

#### 1. 新建 PostgresChatMemoryRepository

路径：`com.ry.ryaiagent.chatmemory.PostgresChatMemoryRepository.java`

实现 Spring AI 的 `ChatMemoryRepository` 接口，用 `session_message` 表存储：

```java
public class PostgresChatMemoryRepository implements ChatMemoryRepository {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public List<String> getConversationIds() {
        // SELECT DISTINCT session_id FROM agent_session WHERE is_deleted = false
    }

    @Override
    public List<Message> getMessages(String conversationId) {
        // SELECT role, content FROM session_message 
        // WHERE session_id = ? AND is_deleted = false 
        // ORDER BY created_at ASC
    }

    @Override
    public void addMessages(String conversationId, List<Message> messages) {
        // INSERT INTO session_message (session_id, role, content, ...)
    }

    @Override
    public void clearMessages(String conversationId) {
        // UPDATE session_message SET is_deleted = true WHERE session_id = ?
    }
}
```

#### 2. 修改 LoveApp

```java
// 原来
MessageWindowChatMemory chatMemory = MessageWindowChatMemory.builder()
    .chatMemoryRepository(new InMemoryChatMemoryRepository())  // ← 内存，重启丢失
    .maxMessages(20)
    .build();

// 改为
MessageWindowChatMemory chatMemory = MessageWindowChatMemory.builder()
    .chatMemoryRepository(postgresChatMemoryRepository)  // ← 持久化到 RDS
    .maxMessages(20)
    .build();
```

#### 3. 修改 Agent Controller

代码工匠和学术研究员当前每次请求新建 Agent 实例，`messageList` 为空。

改造方案：
- 在 `AgentController` 中，创建 Agent 实例后，从 `session_message` 表加载历史消息到 `messageList`
- 用 `sessionId` 参数标识不同的对话

```java
// 伪代码
CodeCraftsmanAgent agent = codeCraftsmanConfig.createCodeCraftsmanAgent(...);
// 加载历史消息
List<Message> history = sessionService.getMessages(sessionId);
agent.getMessageList().addAll(history);
// 执行
return agent.runFlux(request.getMessage());
```

### 关键文件

- 后端：`src/main/java/com/ry/ryaiagent/chatmemory/PostgresChatMemoryRepository.java`（新建）
- 后端：`src/main/java/com/ry/ryaiagent/app/LoveApp.java`（改，替换 InMemory）
- 后端：`src/main/java/com/ry/ryaiagent/controller/AgentController.java`（改，加载历史消息）
- 后端：`src/main/java/com/ry/ryaiagent/service/SessionService.java`（复用功能一的）

---

## 踩坑提醒（绝对不要再踩）

### 1. DashScope Embedding 维度
- **必须用 `text-embedding-v2`**（1536 维），`text-embedding-v3` 最多 1024 维，与现有表不兼容

### 2. PGVector 表 id 类型
- **必须用 UUID**，不能用 BIGSERIAL。Spring AI PgVectorStore 生成 UUID 类型的 id

### 3. YAML 中的密码
- RDS 密码 `Ry123+++` 中的 `+` 需要**双引号**包裹

### 4. Maven 编译
- **用 PowerShell** 运行 `.\mvnw.cmd compile`，Git Bash 下有 classpath 问题
- 必须设置 `$env:JAVA_HOME = "D:\soft\Java\jdk-21"`

### 5. @Lazy + ObjectProvider
- CGLIB 无法代理数组，用 `ObjectProvider<ToolCallback[]>` 延迟注入

### 6. iText 9 API
- 用 `setFont()` 替代 `setBold()`，用 `setFont("monospace")` 替代 `setFontFamily("monospace")`

### 7. Hutool JSONArray.toList()
- 需要 `toList(String.class)` 传参数，无参调用编译报错

### 8. 前后端 API 路径对齐
- 每次新增接口，**必须同时检查**前端 `ChatView.vue` 的 `apiPath` 和后端 `@RequestMapping` 是否一致

### 9. SSE 事件格式
- 代码工匠和学术研究员返回 **JSON 格式**（`isJson: true`），恋爱大师和 YuManus 返回**纯文本**（`isJson: false`）
- 新增路由 Agent 时，统一用 JSON 格式

### 10. Flyway 迁移
- RDS 上已有 `love_app_vectors` 和 `academic_vectors` 表，V3 脚本用 `CREATE TABLE IF NOT EXISTS` 不会冲突
- 新增迁移脚本时，版本号递增（V4、V5...），不要修改已有的 V1-V3

---

## 启动命令

```bash
# 后端
cd D:\WorkBuddy\ry-ai-agent
set JAVA_HOME=D:\soft\Java\jdk-21
.\mvnw.cmd spring-boot:run

# 前端（另一个终端）
cd D:\WorkBuddy\ry-ai-agent\ry-ai-agent-frontend
npm.cmd install   # 首次
npm.cmd run dev
```

- 后端：`http://localhost:8123/api`
- 前端：`http://localhost:3000`
- Swagger：`http://localhost:8123/api/swagger-ui.html`
