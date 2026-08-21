# Project Memory - ry-ai-agent

## Project Overview
- Multi-agent AI system with Spring Boot 3.4.4 + Spring AI 1.0.0 + DashScope (qwen-plus)
- Two agents: Code Craftsman Agent + Academic Researcher Agent
- Database: Alibaba Cloud RDS PostgreSQL with pgvector extension

## Critical Technical Notes
- **PgVectorStore id type MUST be UUID** (not BIGSERIAL). Spring AI generates UUID ids for documents.
- Two separate vector tables: `love_app_vectors` (LoveApp) and `academic_vectors` (Academic Researcher)
- `@Primary` on loveAppVectorStore, `@Qualifier("academicVectorStore")` on AcademicKnowledgeBase
- `@Lazy` on all DB-dependent beans to allow startup without RDS (if RDS unreachable)
- `ObjectProvider<ToolCallback[]>` for lazy injection of arrays (cannot CGLIB proxy arrays)
- iText 9: use `setFont()` instead of `setBold()`, use `setFont("monospace")` instead of `setFontFamily("monospace")`
- PDFBox 3.0.4 for PDF parsing

## RDS Connection
- Host: `pgm-2ze35dr08wjkom718o.rwlb.rds.aliyuncs.com:5432/vector_rag`
- User: `academic_user`, Password: `Ry123+++` (note: + requires double quotes in YAML)
- IDEA connects directly (no SSH tunnel)
- Python psycopg2 can also connect directly

## Project Structure
- Agent prompts: `src/main/resources/prompts/`
- Design docs: `docs/design/`
- Vector SQL: `src/main/resources/sql/`
- RAG: `com.ry.ryaiagent.rag.*`
- Tools: `com.ry.ryaiagent.tool.research.*`
- Agent: `com.ry.ryaiagent.agent.academic.*`
- Test scripts: `scripts/test/`
- Test reports: `docs/test/`

## DashScope Embedding
- `text-embedding-v2` = 1536 dimensions (matches Spring AI config and PGVector tables)
- `text-embedding-v3` = max 1024 dimensions (NOT compatible with current 1536-dim tables)
- Always use `text-embedding-v2` for this project

## SSE 事件流架构
- BaseAgent 定义 `runFlux(String)` 抽象方法 + `jsonEvent`/`emitSinkEvent`/`escapeJson` 工具方法
- ToolCallAgent 是 abstract class，提供 `thinkForStream(sink, step)` / `actForStream(sink, step)`
- CodeCraftsmanAgent / AcademicResearcherAgent / YuManus 各自实现 `runFlux()`
- 事件 type 固定集合：thinking / tool_call / tool_result / step / answer / done / error
- 前端 `isJson=true` 解析 JSON 事件，`isJson=false`（恋爱大师）纯文本流式
- 中间过程（thinking/tool_call/tool_result）只前端展示，不写入 session_message 表
- 只把 answer 类型最终回答落库（后端 AgentController.doOnComplete + 前端只把 answer 写入 msg.content）

## 版本基线
- **第一版 (v1)**：git tag `v1`，commit `19473f9`，会话持久化修复完成后的稳定基线
  - 回退命令：`git checkout v1 -- .`
  - 核心状态：ChatView.vue 已移除 autoUpdateTitle、handleNewChat 立即创建 DB session；Sidebar.vue 删除后导航离开
- **第二版 (v2)**：git tag `v2`，commit `5e9df4a`，对话记忆持久化完成
  - 回退命令：`git checkout v2 -- .`
  - 核心改动：PostgresChatMemoryRepository 新增（基于 session_message 表 + JdbcTemplate）；LoveApp 接入替换 InMemory；AgentController/RouterAgentController 创建 Agent 后加载历史消息注入 messageList
- **第三版 (v3)**：git tag `v3`，commit `9c7ad6b`，多Agent协作完成
  - 回退命令：`git checkout v3 -- .`
  - 核心改动：AgentOrchestrator 编排器（串行：学术研究员 → 代码工匠，handoff 事件）；AgentRouter 支持 `code+academic` 组合标签；RouterAgentController 新增 `routeToCollaboration` 分支；ChatWindow.vue 根据 `agent_source` 渲染不同 Agent 图标；ChatView.vue 解析 `agent_source` + `handoff` 事件
- **第四版 (v4)**：git tag `v4`，commit `92713cb`，高德 MCP 替换 Brave Search
  - 核心改动：mcp-servers.json 只配 amap-maps；application.yml 删除 brave-search 配置；BraveSearchRateLimitInterceptor 删除；YuManusAgent 重构为 per-request + 加载 amap 工具；AgentOrchestrator 加 buildYuManusTools + isAmapTool 三段过滤
- **第五版 (v5)**：git tag `v5`，commit `4889a79`，学术搜索 + Prompt 修复
  - 核心改动：Semantic Scholar→OpenAlex 替换（QQ 邮箱可访问、无需 Key）；arXiv HTTPS 跳转修复（`setMaxRedirectCount(3)`）；OpenAlex 过滤字段 `search→default.search` 修复；学术研究员 prompt 加"不要宣布而不执行"自检规则
- **第七版 (v7)**：多人环境安全加固
  - 核心改动：agent_session 新增 user_id；WorkspaceConfig 统一管理路径；文件工具按 userId 隔离；安全校验防跨用户越权；定时清理 .sandbox/reports 过期文件；userId 默认 fallback 为 "default"

## 安全审计发现（云部署前）
- **P0 CRITICAL**：(1) CodeExecutionTool ProcessBuilder回退=宿主机RCE，必须开Docker或禁用回退；(2) 零认证—所有API裸奔；(3) CORS `allowedOriginPatterns("*")` + `allowCredentials(true)`
- **P1 HIGH**：(4) Knife4j生产环境暴露；(5) 响应/prompt泄露服务器绝对路径；(6) 无速率限制→Token费用爆炸；(7) SessionController无越权校验
- **P2 MEDIUM**：(8) generateTitleByLLM prompt注入；(9) MCP npx -y自动确认；(10) 错误信息泄露内部细节；(11) 无HTTPS强制；(12) DB用户名硬编码默认值

## 安全加固已实施（2026-08-21）
- **P0-1 ✅**: CodeExecutionTool 已禁用 ProcessBuilder 回退，Docker 不可用时直接拒绝执行
- **P0-2 ✅**: Spring Security + JWT 认证框架已部署
  - 登录: POST /api/auth/login → 返回 JWT Token
  - 验证: Header `Authorization: Bearer <token>` 或 查询参数 `?token=<token>`
  - 放行: /auth/*, /doc.html, /swagger-ui/**, OPTIONS预检
  - 管理员账号: 环境变量 ADMIN_USERNAME / ADMIN_PASSWORD
  - JWT密钥: 环境变量 JWT_SECRET（至少32字符）
- **P0-3 ✅**: CORS 收紧到配置白名单
  - CorsConfig 已清空，CORS 统一到 SecurityConfig
  - 允许域名: 环境变量 CORS_ALLOWED_ORIGINS（逗号分隔）
  - 默认: http://localhost:5173,http://localhost:3000
- **P1~P2 待修**: Knife4j生产关闭、路径泄露、速率限制、SessionController越权等

## 部署上线注意事项（老板要求：每次部署前必须提醒）
1. **RDS 隔离**：本地和云服务器共用同一 RDS → 必须换全新 RDS 实例隔离测试数据。
2. **文件路径**：工作目录统一由 `app.workspace.base-path` 配置，禁止硬编码。PDF 导出存云服务器磁盘。
3. **用户数据隔离（v7 已实现）**：agent_session 有 user_id 字段，文件工具按 userId 隔离目录，默认 fallback 为 "default"。

## 学术搜索工具（PaperSearchTool）
- **arXiv**：必须用 HTTPS（`https://export.arxiv.org/api/query`），HTTP 会 301 重定向，Hutool 需手动启用重定向
- **arXiv 标题搜索**：标题式查询（5+词含虚词）自动用 `ti:` 前缀替代 `all:`，提高精确匹配
- **arXiv ID 版本号**：解析时去掉 v1/v2 后缀（`arxivId.replaceAll("v\\d+$", "")`）
- **OpenAlex**（v3 起替换 Semantic Scholar）：免费无需 Key，加 `mailto=` 进 polite pool (10 RPS)
  - 250M+ 论文，引用数据齐全，支持按引用数排序（`sort=cited_by_count:desc`）
  - 标题搜索用 `filter=title.search:`，通用搜索用 `search=` 参数
  - 摘要存储为 inverted index，需重建（`reconstructAbstract()` 方法）
  - 配置：yml `app.academic-researcher.openalex.mailto`，填邮箱即可
  - QQ 邮箱可直接用（不同于 S2，OpenAlex 不限制邮箱）
- **Semantic Scholar 已移除**（v3）：无 Key 时 429 限流严重，申请被拒（qq.com 被封），用 OpenAlex 替代
- **PubMed**：适合生物医学论文，计算机科学论文覆盖差

## MCP 工具架构（当前：高德地图）
- **mcp-servers.json**：仅配置 `amap-maps`（Stdio 模式，npx.cmd 启动，AMAP_MAPS_API_KEY 从环境变量读取）
- **Brave Search 已完全移除**：BraveSearchRateLimitInterceptor 已删除，yml 中 brave-search 配置已清除
- **工具隔离**：高德地图 MCP 工具仅 YuManusAgent 加载（通过 `isAmapTool()` 筛选），代码工匠/学术研究员/恋爱大师不加载
- **部署注释**：Linux 服务器 command 从 `npx.cmd` 改为 `npx`；高德 MCP 仅支持地理天气类工具，无通用网页搜索
- **YuManusAgent**：per-request 创建，工具集 = TerminateTool + 高德 MCP 工具
- **CodeExecutionTool Docker 沙箱 → 云服务器 Docker**：当前 `docker.enabled=false`，本地降级模式只支持 Python/JS/Java/SQL。计划迁移到云服务器 Docker，支持全语言（C++/Go/Rust/TS 等）
  - 方案 A（首选）：DOCKER_HOST 远程直连，代码零修改，`set DOCKER_HOST=tcp://云服务器IP:2375`
  - 方案 B（备选）：改代码用 Docker REST API，更安全，适合生产
  - 云服务器需构建 `code-craftsman-sandbox:latest` 镜像（含 python3/node/g++/gcc/go/rustc/sqlite3/jdk/ts-node）
  - 安全组需限制只放行本机 IP
