# HANDOFF6.md — 交接文档

> 写给下一个完全没有上下文的新会话。最后更新：2026-08-21 22:12

---

## 一、项目概况

**ry-ai-agent** — 多 Agent AI 系统，用户通过网页与不同 AI Agent 对话。

| 层 | 技术 |
|---|---|
| 后端 | Spring Boot 3.4.4 + Spring AI 1.0.0 + DashScope (qwen-plus) |
| 前端 | Vue 3 + Vite + vue-router + axios + marked（**没有 Element Plus，绝对不要用**） |
| 数据库 | 阿里云 RDS PostgreSQL 16 + pgvector 扩展 |
| 认证 | Spring Security + JWT（刚加的，见下文） |
| 构建 | Maven（后端）+ npm/vite（前端） |
| MCP | 高德地图 MCP Server（Stdio 模式，npx.cmd 启动） |

### Agent 清单

| Agent | 功能 | 关键技术 |
|---|---|---|
| 恋爱大师 (LoveApp) | 恋爱建议 | RAG (PGVector + Markdown知识库)，纯文本SSE |
| 代码工匠 (CodeCraftsman) | 写代码/执行代码 | CodeExecutionTool（Docker沙箱，当前禁用） |
| 学术研究员 (AcademicResearcher) | 论文搜索/PDF分析 | arXiv + OpenAlex + PDF-RAG |
| 万能助手 (YuManus) | 地理天气查询 | 高德地图 MCP 工具 |
| 多Agent协作 | 学术→代码串行编排 | AgentOrchestrator + handoff 事件 |

### 数据库表（RDS `vector_rag` 库）

| 表 | 用途 | Flyway 版本 |
|---|---|---|
| agent_session | 会话元数据 | V1 |
| session_message | 聊天消息 | V1 |
| love_app_vectors | 恋爱大师 RAG 向量 | V3 |
| academic_vectors | 学术研究员 RAG 向量 | V3 |
| app_user | 用户账号 | V5 |
| flyway_schema_history | 迁移记录 | 自动 |

---

## 二、本次会话完成了什么

### 2.1 PDF-RAG 上线瑕疵修复（commit `c68cc4c`）

- **SSE 路径脱敏**：`ToolResultFormatter.sanitizeToolCallArgs()` 把 tool_call 事件里的服务器绝对路径替换为文件名
- **会话资源清理**：
  - `ClearSessionVectorDocsSkill` — 手动清理工具（删向量+删PDF文件）
  - `SessionResourceCleanTask` — 定时清理（每天凌晨2点，7天过期）
- **PdfVectorStoreSkill** 新增可选 `filePath` 参数，存入向量元数据用于清理追踪

### 2.2 安全审计 + P0 修复（commit `0acbcf0`）

全项目安全审计发现 15 个问题，其中 3 个 P0 CRITICAL 已修复：

| 编号 | 问题 | 修复方案 | 状态 |
|---|---|---|---|
| P0-1 | CodeExecutionTool ProcessBuilder 回退 = 宿主机 RCE | 禁用回退，Docker 不可用时拒绝执行 | ✅ |
| P0-2 | 零认证 — 所有 API 裸奔 | Spring Security + JWT 认证框架 | ✅ |
| P0-3 | CORS `allowedOriginPatterns("*")` + `allowCredentials(true)` | CORS 收紧到 yml 白名单 + localhost 通配 | ✅ |

**JWT 认证细节：**
- 登录: `POST /api/auth/login` → 返回 JWT Token
- 验证: `Authorization: Bearer <token>` 或 `?token=<token>`
- 放行: `/auth/*`, OPTIONS 预检
- 管理员: 环境变量 `ADMIN_USERNAME` / `ADMIN_PASSWORD`
- JWT 密钥: 环境变量 `JWT_SECRET`（至少 32 字符）

**前端 JWT 对接：**
- `views/Login.vue` — 登录页（纯 HTML/CSS，**无 UI 库**）
- `utils/auth.js` — localStorage + 内存双层缓存
- `api/index.js` — axios 拦截器自动加 Bearer Token + 401 跳登录
- `router/index.js` — 全局守卫，未登录跳 `/login`
- SSE GET 用 `?token=` 查询参数，POST 用 Authorization Header
- `AppLayout.vue` — 右上角用户菜单（头像+下拉+退出）

### 2.3 用户注册/管理功能（commit `bbcf6ba`）

| 新增 | 说明 |
|---|---|
| `entity/AppUser` + `UserRole` | 用户实体 + 角色枚举（ADMIN/USER） |
| `repository/AppUserRepository` | JdbcTemplate 实现（与项目风格一致） |
| `service/UserService` | 注册/查询/改密码/重置/删除 + ApplicationRunner 自动初始化 admin |
| `views/Register.vue` | 注册页 |
| `db/migration/V5__create_app_user.sql` | Flyway 自动建表 |

**AuthController 扩展接口：**
- `POST /auth/register` — 注册（成功自动登录返回 token）
- `GET /auth/users` — 管理员查看用户列表（`@PreAuthorize("hasRole('ADMIN')")`）
- `PUT /auth/password` — 改密码
- `PUT /auth/reset-pwd` — 管理员重置密码
- `DELETE /auth/users/{username}` — 管理员删除用户

**SessionController 越权修复：**
- 所有接口从 SecurityContext 取当前 userId
- `listSessions` 按 userId 过滤
- `getMessages/updateTitle/delete` 校验 `isSessionOwnedByUser()`

**已验证：注册 + 登录 + 会话隔离均正常。**

---

## 三、当前状态

### Git 状态
- 最新 commit: `bbcf6ba`（用户注册/管理 + Session 越权修复 + Flyway V5）
- 工作区干净，无未提交改动
- 已有 tag: v1~v8（v8 是之前的，当前安全加固版还没打 tag）

### 运行状态
- 后端: 本地 `localhost:8123`，profile `local`
- 前端: `localhost:3000~3005`（vite 自动顺延端口）
- 数据库: 连的是**旧 RDS**（`pgm-2ze35dr08wjkom718o.rwlb.rds.aliyuncs.com:5432/vector_rag`）
- IDEA 里 `postgres@aliyun-rds` 连接 = 同一个 RDS 实例的重复配置（可以删掉）
- 新 RDS（如果存在）完全为空，Flyway 没跑过

### 环境变量（本地）
- `DASHSCOPE_API_KEY` — 通义千问 API Key
- `DB_PASSWORD` — RDS 密码（默认 `Ry123+++`，yml 里 + 要双引号）
- `AMAP_MAPS_API_KEY` — 高德地图 MCP Key
- `ADMIN_USERNAME` / `ADMIN_PASSWORD` — 管理员账号（默认 admin/admin123）
- `JWT_SECRET` — JWT 签名密钥（默认 changeme... 上线必须改）

---

## 四、还没做的事（下一步）

### P1 安全问题（上线前必须修）

| 编号 | 问题 | 预估 |
|---|---|---|
| P1-4 | Knife4j/Swagger 生产环境暴露（`knife4j.enable: true`） | 10分钟 |
| P1-5 | 响应/prompt 泄露服务器绝对路径（FileUploadController 返回 filePath） | 1小时 |
| P1-6 | 无速率限制 → Token 费用爆炸 | 1小时 |
| ~~P1-7~~ | ~~SessionController 无越权校验~~ | ✅ 已修 |

### P2 安全问题（可延后但别太久）

| 编号 | 问题 |
|---|---|
| P2-8 | `generateTitleByLLM` prompt 注入（拼接原始 userMessage） |
| P2-9 | MCP `npx.cmd -y` 自动确认（应固定版本号） |
| P2-10 | 错误信息泄露内部细节（`e.getMessage()` 直接返回客户端） |
| P2-11 | 无 HTTPS 强制（需 Nginx 配置） |
| P2-12 | `DB_USERNAME` 硬编码默认值（应该 Fail Fast） |

### 云部署准备清单

1. **新 RDS 初始化** — 如果用新 RDS，改 `application-local.yml` URL → 重启 → Flyway 自动建表
2. **Docker 沙箱** — `docker.enabled=true` + 云服务器装 Docker + 构建沙箱镜像
3. **环境变量** — `JWT_SECRET` / `ADMIN_PASSWORD` / `CORS_ALLOWED_ORIGINS` / `DB_URL` / `DB_PASSWORD`
4. **HTTPS** — Nginx 反代 + SSL 证书 + HSTS
5. **Knife4j 生产关闭** — `knife4j.enable: false` 或 `@Profile("!prod")`
6. **速率限制** — Nginx `limit_req` 或 Spring Resilience4j
7. **MCP npx.cmd→npx** — Linux 服务器命令不同
8. **前端打包部署** — `npm run build` → Nginx 静态文件

---

## 五、踩过的坑（绝对不要再踩）

### 🔴 致命级

1. **Element Plus 根本没装** — `package.json` 里没有 element-plus，但 AppLayout.vue 写了 `import { ElMessage } from 'element-plus'` → vite 直接炸。**写新组件前先看 package.json！** 前端只用纯 HTML/CSS + vue3 composition API。

2. **Flyway 迁移只认 `db/migration/` 目录** — 把 `app_user.sql` 放在 `sql/` 目录里，Flyway 完全不跑，启动报 `relation "app_user" does not exist`。**所有建表脚本必须放 `src/main/resources/db/migration/` 下，命名 `V{n}__description.sql`。**

3. **CodeExecutionTool Docker 回退** — 之前 Docker 不可用会回退 ProcessBuilder 直接在宿主机执行代码 = RCE。已修复为拒绝执行。**绝对不要恢复 ProcessBuilder 回退。**

### 🟠 严重级

4. **CORS 端口不匹配** — vite 配 `port: 3000` 但 3000 被占会自动顺延到 3001/3002...，CORS 白名单只写 3000 → 预检失败 → 浏览器报 Network Error。**开发时 CORS 要加 3000~3005 或用 localhost 通配；生产用环境变量注入真实域名。**

5. **EventSource 不支持自定义 Header** — GET SSE 用 `new EventSource(url)` 无法加 `Authorization` header。**必须用 `?token=xxx` 查询参数传 JWT。** POST SSE 用 fetch+ReadableStream 可以加 Header。

6. **YAML 中 + 号要双引号** — 密码 `Ry123+++` 在 yml 裸写会被解析为其他类型。**必须 `password: "${DB_PASSWORD:Ry123+++}"` 加引号。**

7. **PgVectorStore id 类型必须 UUID** — Spring AI 文档存入 PGVector 会生成 UUID id，如果表 id 列用 BIGSERIAL 会报类型不匹配。**vector 表 id 一律 UUID。**

8. **DashScope embedding 只用 text-embedding-v2** — v2 = 1536 维（匹配当前表），v3 = 最多 1024 维（不兼容）。**绝对不要换 v3。**

### 🟡 注意级

9. **arXiv 必须用 HTTPS** — HTTP 地址 301 重定向，Hutool 默认不跟随重定向。需要 `setMaxRedirectCount(3)` 或直接用 HTTPS。

10. **OpenAbstract inverted index** — OpenAlex 论文摘要是 inverted index 格式，必须用 `reconstructAbstract()` 方法重建。

11. **IDEA 数据库面板 schema 折叠** — 连上 RDS 后表不显示，不是没表，是 `public` schema 默认折叠。**点开 `public` 就能看到了。**

12. **application-local.yml 硬编码 RDS 地址** — 这个文件是本地开发用的，不要提交到远程仓库泄露 RDS 连接信息。

---

## 六、关键文件速查

| 用途 | 路径 |
|---|---|
| 后端主配置 | `src/main/resources/application.yml` |
| 本地开发配置 | `src/main/resources/application-local.yml`（连 RDS、DashScope Key） |
| Flyway 迁移 | `src/main/resources/db/migration/V1~V5.sql` |
| Agent Prompt | `src/main/resources/prompts/` |
| MCP 配置 | `src/main/resources/mcp-servers.json` |
| 安全框架 | `com.ry.ryaiagent.security.*`（JwtUtil/Filter/EntryPoint） |
| 安全配置 | `com.ry.ryaiagent.config.SecurityConfig` |
| 用户管理 | `com.ry.ryaiagent.service.UserService` + `repository.AppUserRepository` |
| 认证接口 | `com.ry.ryaiagent.controller.AuthController` |
| 会话接口 | `com.ry.ryaiagent.controller.SessionController`（已加 userId 过滤） |
| 代码沙箱 | `com.ry.ryaiagent.tool.CodeExecutionTool`（Docker only，回退已禁用） |
| 前端登录 | `ry-ai-agent-frontend/src/views/Login.vue` |
| 前端注册 | `ry-ai-agent-frontend/src/views/Register.vue` |
| 前端认证工具 | `ry-ai-agent-frontend/src/utils/auth.js` |
| 前端 API | `ry-ai-agent-frontend/src/api/index.js`（含 axios 拦截器 + SSE token） |
| 前端路由 | `ry-ai-agent-frontend/src/router/index.js`（含全局守卫） |

---

## 七、启动验证步骤

1. 确保 RDS 可达（`application-local.yml` 里的地址）
2. 后端: IDEA 运行 `RyAiAgentApplication`（profile: local）
3. 前端: `cd ry-ai-agent-frontend && npm run dev`
4. 浏览器访问 `http://localhost:3xxx`（vite 会显示实际端口）
5. 自动跳 `/login` → 输入 `admin / admin123` → 进首页
6. 或点"立即注册"创建新用户
7. 右上角头像下拉可退出登录
