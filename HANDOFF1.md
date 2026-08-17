# HANDOFF1.md — 项目交接文档

> 最后更新：2026-08-17 00:55 | 写给下一个完全没有上下文的新会话
>
> 本文档是 HANDOFF.md 的增量更新版，覆盖 Phase 4.5 ~ Phase 6 + tool_result 格式化修复的所有工作。

---

## 一、项目概览

**项目名称**：ry-ai-agent
**项目定位**：多智能体 AI 系统，包含 5 个入口（1 个路由 + 4 个专家直通）
**项目根目录**：`D:\WorkBuddy\ry-ai-agent`

### 技术栈

| 层 | 技术 | 版本 |
|---|---|---|
| 后端框架 | Spring Boot | 3.4.4 |
| AI 框架 | Spring AI + Spring AI Alibaba | 1.0.0 / 1.0.0.2 |
| LLM | DashScope qwen-plus | — |
| Embedding | DashScope text-embedding-v2 | **1536 维**（必须用 v2，不能用 v3） |
| 数据库 | 阿里云 RDS PostgreSQL + pgvector | — |
| 前端 | Vue3 + Element Plus + Vite | — |
| Java | JDK 21 | — |
| 构建工具 | Maven（本地路径 `D:/Maven/apache-maven-3.8.9-bin/apache-maven-3.8.9/bin/mvn.cmd`） | 3.8.9 |
| 数据库迁移 | Flyway | 已配置 |
| 沙箱 | ProcessBuilder 降级模式（Docker 未启用） | — |

### 5 个智能体入口

| 入口 | 类型 | 后端 API 路径 | 前端路由 |
|------|------|---------------|---------|
| 智能助手 | 路由 Agent（意图识别 → 分发） | `GET /api/router/chat/sse` | smart-assistant |
| 恋爱大师 | ChatClient + RAG + InMemory | `/ai/love_app/chat/sse` | love-master |
| 代码工匠 | ToolCallAgent (ReAct) | `/agent/code/chat/sse` | code-craftsman |
| 学术研究员 | ToolCallAgent (ReAct) + RAG | `/agent/academic/chat/sse` | scholar |
| YuManus | ToolCallAgent (通用兜底) | `/ai/manus/chat` | super-agent |

**智能助手**是默认入口，自动识别用户意图分发到对应专家。用户也可以通过「专家直通」折叠分组直接选择指定专家。

---

## 二、已完成的工作（Phase 4.5 ~ Phase 6）

### Phase 4.5：SSE 思考流式输出 BUG 修复

**问题**：SSE 中间思考过程（thinking/tool_call/tool_result）无法实时流式输出，页面一直转圈，全部事件一次性返回。

**根因**：Agent ReAct 循环 `for(maxSteps)` 写在 `Flux.create` 回调内部，但同步阻塞了 subscriber 线程，导致事件无法逐个 flush。

**修复**：将 ReAct 循环包在 `Schedulers.boundedElastic().schedule()` 中，让循环在独立线程执行，subscriber 线程可以逐个 flush 事件。

**涉及文件**：
- `CodeCraftsmanAgent.java` — `runFlux()` 中 ReAct 循环包在 `Schedulers.boundedElastic().schedule()`
- `AcademicResearcherAgent.java` — 同上

### Phase 4.6：Vue 3 Reactive Proxy BUG 修复

**问题**：`addAssistantMessage()` 返回的 `msg` 对象不是 reactive proxy，后续修改 `msg.content` 等属性不触发视图更新。

**根因**：Vue 3 的 `ref([])` 会在 `push` 时自动把对象包装成 reactive proxy，但原始 `msg` 引用不是 proxy。

**修复**：`return messages.value[messages.value.length - 1]` 返回 reactive proxy。

### Phase 4.7：思考过程 UI 优化 + SSE 终止中断能力

**Task #19：tool_result 内容展示优化**
- `ChatWindow.vue` 新增 `extractResultSummary`（容错版）+ `extractResultDetail`（可折叠详情）
- 实时思考步骤中 tool_result 显示友好摘要 + 可折叠详情

**Task #20：终止按钮完整功能**
- `BaseAgent.java` 新增 `volatile boolean cancelled` 标志
- `CodeCraftsmanAgent.java` / `AcademicResearcherAgent.java` — ReAct 循环检查 `isCancelled()`，cancelled 时推送 `done("Cancelled by user")`
- `AgentController.java` — SSE 接口增加 `doOnCancel()` 回调，设置 `agent.setCancelled(true)` + 保存已有 answer 片段
- `ChatView.vue` — `handleStop` 增强：关闭 EventSource → 设置标志位 → 保留已有 answer 片段 + 追加「已停止生成」提示

### Phase 5：会话标题自动生成 + 侧边栏历史会话展示优化

**后端**：
1. `SessionService.java` — 注入 `ObjectProvider<ChatModel>`，保存第一条用户消息后异步调用 LLM 生成 5-15 字标题
   - 幂等控制：只有 title="新对话" 时才触发
   - 降级策略：LLM 失败时取用户消息前 20 字
   - 新增 `getFirstUserMessage(sessionId)` 供前端兜底展示
2. `SessionController.java` — `GET /api/session/list` 对 title="新对话" 的会话额外返回 `firstUserMessage` 字段

**前端**：
3. `Sidebar.vue` — `getDisplayTitle` 函数兜底展示；hover 操作按钮（重命名/删除）；监听 `session-updated` 事件自动刷新
4. `ChatView.vue` — `done` 事件中延迟 3 秒后 `window.dispatchEvent(new CustomEvent('session-updated'))` 通知侧边栏刷新

### Phase 6：路由 Agent（智能自动入口）

**后端新增**：
1. `AgentRouter.java` — 意图识别路由组件，内置路由 Prompt，只输出固定标签 code/academic/love/general，temperature=0.0，兜底返回 general
2. `RouterAgentController.java` — `GET /api/router/chat/sse`，调用 AgentRouter 做意图识别 → switch 分发到对应专家 Agent → SSE 流透传 + 开头增加 `meta` 事件标注路由来源
   - 恋爱大师纯文本流包装成 JSON answer 事件格式 + done 事件
3. `application.yml` — 新增 `app.router.enabled/model/temperature` 配置

**后端修改**：
4. `YuManus.java` — System Prompt 从"万能助手"改为"通用 AI 助手"，定位为 general 兜底

**前端修改**：
5. `ChatView.vue` — 新增 `smart-assistant` 配置；处理 `meta` 事件；头部显示「由XX回答」来源标签
6. `Sidebar.vue` — 顶部新增智能助手（大图标高亮）；专家折叠到「专家直通」分组
7. `router/index.js` — 路由白名单新增 `smart-assistant`

### 修复：tool_result 前端格式化渲染不生效

**根因**：`formatToolResult`（ChatView.vue）已将原始 JSON 转成 Markdown 文本存入 `toolResults` 数组，`formatToolResultCard`（ChatWindow.vue）尝试解析 Markdown 为 JSON 必然失败。

**修复**：
1. ChatView.vue — `tool_result` 事件处理时同时存 `_rawToolResults`（原始 JSON 后端下发）
2. ChatView.vue — 重写 `formatToolResult` + `formatParsedToolResult`，输出友好中文提示
3. ChatWindow.vue — 新增 `getToolResultCard(msg, index)` 带缓存函数，优先从 `_rawToolResults` 取原始 JSON 解析为卡片
4. 降级：`formatToolResultCard` 解析失败时，`renderMarkdown(tr)` 渲染友好文本（`formatToolResult` 已输出友好格式）

---

## 三、当前卡在哪 / 未完成项

### 🔴 必须验证

1. **tool_result 格式化渲染是否生效**：代码已改完，但**未实际运行验证**。需要启动前后端，用智能助手发一条代码类问题，观察：
   - 实时思考步骤中 tool_result 是否显示友好摘要（`✅文件写入成功｜路径：xxx，共 N 行`）
   - 折叠面板中 tool_result 是否显示友好卡片（非裸 JSON）
   - 控制台是否打印 `[ToolResult]` 和 `[ToolResultCard]` 调试日志
   - JSON 解析失败时是否正确降级，不白屏

2. **路由 Agent 意图识别准确率**：未实测。需要验证：
   - 代码类问题 → 路由到代码工匠
   - 论文检索类问题 → 路由到学术研究员
   - 情感恋爱问题 → 路由到恋爱大师
   - 普通问题 → 路由到 YuManus 兜底
   - 路由后 meta 事件是否正确显示「由XX回答」来源标签

3. **会话标题自动生成**：未实测。需要验证：
   - 新建对话发送第一条消息后，侧边栏标题是否从"新对话"更新为 LLM 生成的标题
   - 刷新页面后标题是否保持
   - LLM 生成标题失败时是否降级为用户消息前 20 字

### 🟡 功能不完整

4. **学术研究员本地知识库只有 10 篇论文**：本地 RAG 覆盖面太小，但外部搜索（Semantic Scholar + arXiv + PubMed）+ 自动缓存已实现。

5. **学术研究员 PDF 上传后端接口**：前端有 `uploadAcademicPDF()` 函数，但后端 `PDFParseTool` 是 Agent 内部工具，不是 REST 接口。

6. **RAG 跨域召回率低**（62.5%）：学术研究员的 similarity-threshold 当前为 0.7，测试建议降低到 0.3-0.5。

7. **CodeExecutionTool Docker 沙箱**：当前 `docker.enabled=false`，本地降级模式只支持 Python/JS/Java/SQL。计划迁移到云服务器 Docker，支持全语言。

### 🟢 待讨论

8. **侧边栏右键菜单后端接口**：Phase 5 中只做了 UI 占位（重命名/删除），删除接口已有 `DELETE /api/session/{sessionId}`，重命名接口已有 `PUT /api/session/{sessionId}/title`，但前端 hover 按钮的点击事件是否已对接需确认。

---

## 四、下一步计划

### 优先级 P0（验证修复）
1. **启动后端**：`cd D:\WorkBuddy\ry-ai-agent && "D:/Maven/apache-maven-3.8.9-bin/apache-maven-3.8.9/bin/mvn.cmd" spring-boot:run -DskipTests`
2. **启动前端**：`cd ry-ai-agent-frontend && npm.cmd run dev`
3. **验证 tool_result 格式化渲染**：发代码类问题，确认友好中文提示 + 控制台调试日志
4. **验证路由 Agent**：测试 4 种意图路由 + meta 来源标签
5. **验证会话标题自动生成**：新对话发消息后观察侧边栏标题更新

### 优先级 P1（功能完善）
6. **学术研究员 RAG 阈值调优**：similarity-threshold 从 0.7 降到 0.5
7. **学术研究员 PDF 上传 REST 接口**：补充后端接口
8. **CodeExecutionTool 云服务器 Docker 迁移**：方案 A（DOCKER_HOST 远程直连）

### 优先级 P2（增强）
9. **本地知识库扩展**：批量导入论文
10. **HikariCP 连接池调优**：从默认 5 调到 10-20
11. **侧边栏 hover 按钮对接后端接口**：确认重命名/删除功能是否完整

---

## 五、踩过的坑（绝对不要再踩）

### 🔴 坑 1：DashScope Embedding 维度不匹配
- **问题**：`text-embedding-v3` 最多 1024 维，PGVector 表是 1536 维，API 返回 400 错误
- **正确做法**：**必须用 `text-embedding-v2`**，输出 1536 维

### 🔴 坑 2：PGVector 表 id 类型必须为 UUID
- **问题**：Spring AI PgVectorStore 生成 UUID 类型的 id，表用 BIGSERIAL 会报类型不匹配
- **正确做法**：`id UUID DEFAULT gen_random_uuid() PRIMARY KEY`

### 🔴 坑 3：Flux.create 中 ReAct 循环阻塞 subscriber 线程
- **问题**：`for(maxSteps)` 同步阻塞在 `Flux.create` 回调中，事件无法逐个 flush，全部堆积到最后一次性返回
- **正确做法**：**必须用 `Schedulers.boundedElastic().schedule()`** 将 ReAct 循环放在独立线程执行
- **位置**：`CodeCraftsmanAgent.java`、`AcademicResearcherAgent.java` 的 `runFlux()` 方法

### 🔴 坑 4：Vue 3 Reactive Proxy 丢失
- **问题**：`messages.value.push(msg)` 后返回原始 `msg` 引用，不是 reactive proxy，后续修改不触发视图更新
- **正确做法**：`return messages.value[messages.value.length - 1]` 返回 reactive proxy
- **位置**：`ChatView.vue` 的 `addAssistantMessage()`

### 🔴 坑 5：tool_result 格式化渲染不生效
- **问题**：`formatToolResult` 已将原始 JSON 转成 Markdown，`formatToolResultCard` 收到 Markdown 而非 JSON，解析必然失败
- **正确做法**：**必须同时存原始 JSON**（`_rawToolResults`），卡片解析优先从原始 JSON 取数据
- **位置**：`ChatView.vue` 的 `tool_result` 事件处理、`ChatWindow.vue` 的 `getToolResultCard()`

### 🟡 坑 6：YAML 中的密码特殊字符
- **问题**：RDS 密码 `Ry123+++` 中的 `+` 在 YAML 中需要双引号包裹
- **正确做法**：`password: "${DB_PASSWORD:Ry123+++}"`

### 🟡 块 7：Maven Wrapper 在 Git Bash 下 classpath 问题
- **问题**：`./mvnw` 在 Git Bash 下运行报 classpath 错误
- **正确做法**：用本地 Maven 路径 `"D:/Maven/apache-maven-3.8.9-bin/apache-maven-3.8.9/bin/mvn.cmd"` 或 PowerShell 运行

### 🟡 坑 8：@Lazy + ObjectProvider<ToolCallback[]>
- **问题**：CGLIB 无法代理数组，直接 `@Lazy ToolCallback[]` 会报错
- **正确做法**：用 `ObjectProvider<ToolCallback[]>` 延迟注入

### 🟡 坑 9：iText 9 API 变更
- **问题**：`setBold()` 和 `setFontFamily()` 方法不存在
- **正确做法**：用 `setFont()` 替代 `setBold()`，用 `setFont("monospace")` 替代 `setFontFamily("monospace")`

### 🟡 坑 10：前端 API 路径与后端不匹配
- **问题**：前端 scholar 配置 `/ai/scholar/chat`，后端实际是 `/agent/academic/chat/sse`
- **正确做法**：新增接口时前后端必须对齐

### 🟡 坑 11：前端中文字体乱码（方框/豆腐块）
- **问题**：`Courier New` 字体 CJK 覆盖不全，中文字符显示为方框
- **正确做法**：所有 monospace 字体声明必须加 CJK fallback chain（Microsoft YaHei, PingFang SC, Hiragino Sans GB, Source Han Sans CN, Noto Sans CJK SC）

### 🟡 坑 12：Python subprocess 中文编码乱码
- **问题**：`CodeExecutionTool` 中 Python 子进程输出中文乱码
- **正确做法**：ProcessBuilder 环境变量加 `PYTHONUTF8=1` 和 `PYTHONIOENCODING=utf-8`

---

## 六、SSE 事件流架构（核心！绝对不要改！）

### 事件类型固定集合（7 种）
```
thinking | tool_call | tool_result | step | answer | done | error
```
外加路由 Agent 新增的 `meta` 事件（`{"type":"meta","source":"code","label":"代码工匠"}`）。

### 数据流
```
后端 Agent.runFlux()
  → Flux.create + Schedulers.boundedElastic().schedule()
    → ReAct 循环：thinkForStream → actForStream
      → emitSinkEvent(sink, EVENT_TYPE, content, step, toolName)
  → AgentController.doOnNext（累积 answer）
  → AgentController.doOnComplete（answer 落库 session_message）
  → AgentController.doOnCancel（设置 agent.cancelled=true，保存已有 answer 片段）

前端 ChatView.handleAgentEvent()
  → tool_call:  msg.toolCalls.push(formatted), msg.thinkingSteps.push(...)
  → tool_result: msg.toolResults.push(formatted), msg._rawToolResults.push(rawContent), msg.thinkingSteps.push(...)
  → answer:     msg.content += event.content
  → done:       msg.isStreaming = false, 通知侧边栏刷新
  → meta:       msg.routeSource = event.source, msg.routeLabel = event.label
```

### 硬约束（绝对不要违反）
1. **中间过程（thinking/tool_call/tool_result）不写入 session_message**，只前端展示
2. **只把 answer 和 error 类型事件落库**
3. **恋爱大师保持纯文本 SSE（isJson=false）**，不要改成 JSON 事件
4. **不要新增 SSE 事件类型**（meta 除外，已在 Phase 6 新增）
5. **不要修改 Agent 内部 ReAct 循环逻辑**
6. **不要修改 session_message/ai_session 数据表结构**

---

## 七、关键文件速查

### 后端核心代码

```
src/main/java/com/ry/ryaiagent/
├── agent/
│   ├── BaseAgent.java              # Agent 基类（cancelled 标志、jsonEvent、emitSinkEvent）
│   ├── ReActAgent.java             # ReAct 循环
│   ├── ToolCallAgent.java          # thinkForStream/actForStream
│   ├── YuManus.java                # 通用兜底 Agent（原"万能助手"）
│   ├── router/
│   │   └── AgentRouter.java        # 意图识别路由（temperature=0.0）
│   ├── academic/
│   │   ├── AcademicConfig.java     # 学术研究员配置（@Value 全部外化）
│   │   └── AcademicResearcherAgent.java
│   └── code/
│       ├── CodeCraftsmanConfig.java  # 代码工匠配置（@Value 全部外化）
│       └── CodeCraftsmanAgent.java
├── app/LoveApp.java                # 恋爱大师（ChatClient）
├── controller/
│   ├── AgentController.java        # 代码工匠 + 学术研究员 SSE 接口（含 doOnCancel）
│   ├── AiController.java           # 恋爱大师 + YuManus 接口
│   ├── RouterAgentController.java  # 路由 SSE 接口（meta 事件 + 透传）
│   └── SessionController.java      # 会话管理（list/create/delete/updateTitle）
├── service/
│   └── SessionService.java         # 会话持久化 + 标题自动生成（LLM）
├── rag/                            # RAG 相关（AcademicKnowledgeBase、VectorStoreConfig 等）
└── tool/                           # 工具（CodeExecutionTool、FileReadTool、PaperSearchTool 等）
```

### 前端核心

```
ry-ai-agent-frontend/src/
├── api/index.js                    # API 调用（含 connectSSE）
├── views/ChatView.vue              # 主聊天页面（5 个智能体配置 + SSE 事件处理）
├── components/
│   ├── chat/ChatWindow.vue         # 消息展示（tool_result 友好卡片 + 折叠面板）
│   ├── chat/ChatInput.vue          # 输入框 + 停止按钮
│   └── Sidebar.vue                 # 侧边栏（智能助手 + 专家折叠分组 + hover 操作）
└── router/index.js                 # 路由（含 smart-assistant 白名单）
```

### 配置文件

```
src/main/resources/
├── application.yml              # 主配置（Agent 参数 + router 配置）
├── application-local.yml        # 本地 profile（RDS 连接、API Key）
├── mcp-servers.json             # MCP Server 注册
├── logback-spring.xml           # 日志配置
├── prompts/                     # Agent Prompt 文件
└── db/migration/                # Flyway SQL（V1-V3）
```

---

## 八、RDS 连接信息

```
Host:     pgm-2ze35dr08wjkom718o.rwlb.rds.aliyuncs.com
Port:     5432
Database: vector_rag
User:     academic_user
Password: Ry123+++  (YAML 中需双引号包裹)
```

IDEA 直连，无需 SSH 隧道。

---

## 九、启动命令

```bash
# 后端
cd D:\WorkBuddy\ry-ai-agent
"D:/Maven/apache-maven-3.8.9-bin/apache-maven-3.8.9/bin/mvn.cmd" spring-boot:run -DskipTests

# 前端（另一个终端）
cd D:\WorkBuddy\ry-ai-agent\ry-ai-agent-frontend
npm.cmd run dev
```

- 后端：`http://localhost:8123/api`
- 前端：`http://localhost:3000`
