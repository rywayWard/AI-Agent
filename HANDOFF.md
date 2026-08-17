# HANDOFF.md — 项目交接文档

> 最后更新：2026-08-16 | 写给下一个完全没有上下文的新会话

---

## 一、项目概览

**项目名称**：ry-ai-agent  
**项目定位**：多智能体 AI 系统，包含 4 个智能体：代码工匠、学术研究员、恋爱大师、YuManus 超级智能体  
**项目根目录**：`D:\WorkBuddy\ry-ai-agent`

### 技术栈

| 层 | 技术 | 版本 |
|---|---|---|
| 后端框架 | Spring Boot | 3.4.4 |
| AI 框架 | Spring AI + Spring AI Alibaba | 1.0.0 / 1.0.0.2 |
| LLM | DashScope qwen-plus | — |
| Embedding | DashScope text-embedding-v2 | **1536 维** |
| 数据库 | 阿里云 RDS PostgreSQL + pgvector | — |
| 前端 | Vue3 + Element Plus + Vite | — |
| Java | JDK 21 | — |
| 构建工具 | Maven (wrapper) | 3.9.15 |
| 数据库迁移 | Flyway | 已配置 |
| 沙箱 | ProcessBuilder 降级模式（不依赖 Docker） | — |

### 4 个智能体

| 智能体 | 架构 | 后端 API 路径 | 前端路由 |
|--------|------|---------------|---------|
| 恋爱大师 | ChatClient + RAG + InMemory | `/ai/love_app/chat/sse` | love-app |
| 代码工匠 | ToolCallAgent (ReAct) | `/agent/code/chat/sse` | code-craftsman |
| 学术研究员 | ToolCallAgent (ReAct) + RAG | `/agent/academic/chat/sse` | scholar |
| YuManus | ToolCallAgent (通用) | `/ai/manus/chat` | yu-manus |

---

## 二、已完成的工作

### Phase 1-2：基础架构（之前会话完成）
- Spring Boot 项目搭建，Spring AI 集成
- DashScope (qwen-plus) 接入
- 恋爱大师：ChatClient + PGVector RAG + Markdown 文档入库
- Agent 继承体系：BaseAgent → ReActAgent → ToolCallAgent

### Phase 3.1-3.2：代码工匠 Agent
- 文件读写工具（FileReadTool/FileWriteTool）
- 代码执行沙箱（ProcessBuilder，非 Docker）
- Web 搜索工具
- System Prompt 配置化

### Phase 3.3：学术研究员 Agent 测试优化
- 10 篇 CS 论文测试知识库构建（59 chunks）
- RAG 召回测试：整体 87.5%，精确匹配 100%，跨域 62.5%
- PGVector 并发测试：HikariCP 池瓶颈（默认 5，建议 10-20）
- 测试报告：`docs/test/academic-rag-test-report.md`

### Phase 3.3 补充：Semantic Scholar + 自动缓存
- PaperSearchTool 接入 Semantic Scholar API（获取引用数）
- 搜索结果自动缓存到本地 PGVector（ingestAbstract）
- arXiv/PubMed 搜索结果的 citationCount 通过 Semantic Scholar batch API 补充

### Phase 4：集成、配置、前后端联调（本次会话完成）

**4.1 配置外化（消除硬编码）**
- `application.yml` 完整重写，所有 Agent 参数（model/temperature/maxSteps/tools 开关/RAG 参数）全部外化
- `application-local.yml` 敏感信息通过环境变量占位
- Java 代码：CodeCraftsmanConfig/AcademicConfig/AgentController/YuManus 等全部改用 @Value 注入

**4.2 Flyway 版本化 SQL**
- `V1__init_schema.sql`：agent_session + session_message 表
- `V2__add_pgvector_extension.sql`：pgvector + pgcrypto 扩展
- `V3__create_vector_tables.sql`：love_app_vectors + academic_vectors 表 + HNSW 索引
- pom.xml 已添加 flyway-core + flyway-database-postgresql 依赖

**4.3 PaperSearch MCP Stdio 注册**
- `mcp-servers.json` 新增 paper-search MCP Server

**4.4 前端路径修复 + PDF 上传**
- ChatView.vue：scholar apiPath 从 `/ai/scholar/chat` 修正为 `/agent/academic/chat/sse`
- ChatView.vue：scholar isJson 改为 true
- ChatInput.vue：新增 acceptFiles prop，代码工匠支持代码文件，学术研究员支持 PDF
- api/index.js：新增 chatWithScholar() 和 uploadAcademicPDF()

**4.5 Bug 修复：LoveApp VectorStore Pipeline**
- 修复 splitDocuments/enrichedDocuments 计算了但没入库的 Bug
- 新增启动时自动清空旧数据（clean-on-start 可配置）

**4.6 日志配置**
- `logback-spring.xml`：CONSOLE + FILE + AGENT_FILE 三 appender

**4.7 集成文档**
- `docs/phase4-integration-guide.md`：联调测试用例清单 + 打包部署方案 + 日志监控说明

---

## 三、当前卡在哪 / 未完成项

### 🔴 必须修复才能启动

1. **Flyway 首次迁移可能冲突**：RDS 上已有 `love_app_vectors` 和 `academic_vectors` 表（手动创建的），Flyway V3 脚本会 CREATE TABLE IF NOT EXISTS，应该不会报错，但需要验证。如果报错，需要手动在 RDS 上执行 `CREATE TABLE IF NOT EXISTS flyway_schema_history` 然后 baseline。

2. **前端未安装依赖**：`ry-ai-agent-frontend/node_modules` 可能不存在，首次需要 `npm install`。

3. **YuManus 超级智能体与恋爱大师功能重叠**：用户已识别这个问题，YuManus 目前只是一个"万能助手"（暴力给所有工具），没有专业领域知识，和恋爱大师功能重叠。讨论了改造方案：将 YuManus 重写为 **RouterAgent**（意图识别 + Agent 路由），但**尚未实现**。

### 🟡 功能不完整

4. **学术研究员本地知识库只有 10 篇论文**：虽然有了 Semantic Scholar + arXiv + PubMed 外部搜索，自动缓存也已实现，但本地知识库覆盖面太小（仅 10 篇测试论文）。

5. **学术研究员 PDF 上传后端接口**：前端已添加 `uploadAcademicPDF()` 函数，但后端 `AgentController` 是否有对应的 PDF 上传接口需要确认。`PDFParseTool` 是 Agent 内部工具，不是 REST 接口。

6. **引用数字段 citationCount**：在 `AcademicResponse.java` 中可能没有 `citationCount` 字段，需要补充。

7. **RAG 跨域召回率低**（62.5%）：学术研究员的 similarity-threshold 当前为 0.7，测试建议降低到 0.3-0.5。

### 🟢 待讨论

8. **YuManus 改造为 RouterAgent**：用户已同意方向，等待实现。核心改动：
   - YuManus 重写为路由层，根据用户意图分发到 CodeCraftsman / Academic / LoveApp
   - 保留 allTools 兜底，简单工具调用直接执行
   - 新增 `AgentRouter` 意图识别组件

9. **云部署方案**：本地开发阶段暂不实施，但文档中已预留打包部署方案。

---

## 四、下一步计划

### 优先级 P0（启动验证）
1. **启动后端**：`cd D:\WorkBuddy\ry-ai-agent && set JAVA_HOME=D:\soft\Java\jdk-21 && mvnw.cmd spring-boot:run`
2. **启动前端**：`cd ry-ai-agent-frontend && npm.cmd install && npm.cmd run dev`
3. **浏览器访问**：`http://localhost:3000`，后端 API：`http://localhost:8123/api`
4. **Flyway 迁移验证**：首次启动观察日志，确认迁移成功
5. **按联调测试用例**（`docs/phase4-integration-guide.md`）逐项验证

### 优先级 P1（功能完善）
6. **YuManus 改造为 RouterAgent**：意图识别 + Agent 路由
7. **学术研究员 PDF 上传接口**：确认后端是否有 REST 接口，没有则补充
8. **学术研究员 RAG 阈值调优**：similarity-threshold 从 0.7 降到 0.5

### 优先级 P2（增强）
9. **本地知识库扩展**：批量导入重要论文，或利用自动缓存机制逐步积累
10. **AcademicResponse 补充 citationCount 字段**
11. **HikariCP 连接池调优**：从默认 5 调到 10-20

---

## 五、踩过的坑（绝对不要再踩）

### 🔴 坑 1：DashScope Embedding 维度不匹配
- **问题**：`text-embedding-v3` 最多 1024 维，PGVector 表是 1536 维，API 返回 400 错误
- **正确做法**：**必须用 `text-embedding-v2`**，输出 1536 维，与现有表兼容
- **位置**：`AcademicVectorStoreConfig.java`、`LoveAppVectorStoreConfig.java`、测试脚本

### 🔴 坑 2：PGVector 表 id 类型必须为 UUID
- **问题**：Spring AI PgVectorStore 生成 UUID 类型的 id，如果表用 BIGSERIAL 会报类型不匹配
- **正确做法**：`id UUID DEFAULT gen_random_uuid() PRIMARY KEY`
- **位置**：所有 Flyway SQL 脚本、手动建表 SQL

### 🔴 坑 3：Python 内嵌数据中的特殊字符
- **问题**：Python 字符串中包含 em dash `—`、数学符号 `·` 等特殊字符导致 SyntaxError
- **正确做法**：将数据分离到 JSON 文件，用 `json.load()` 读取
- **位置**：`scripts/test/academic_rag_test.py` → `scripts/test/test_papers.json`

### 🔴 坑 4：Hutool JSONArray.toList() 需要传参数
- **问题**：`fieldsOfStudy.toList()` 无参调用编译报错
- **正确做法**：`fieldsOfStudy.toList(String.class)` 或手动遍历
- **位置**：`PaperSearchTool.java`

### 🟡 坑 5：YAML 中的密码特殊字符
- **问题**：RDS 密码 `Ry123+++` 中的 `+` 在 YAML 中需要双引号包裹
- **正确做法**：`password: "${DB_PASSWORD:Ry123+++}"` 用双引号

### 🟡 坑 6：Maven Wrapper 在 Git Bash 下 classpath 问题
- **问题**：`./mvnw` 在 Git Bash 下运行报 classpath 错误
- **正确做法**：**用 PowerShell** 运行 `.\mvnw.cmd compile`，或设置 `JAVA_HOME=D:\soft\Java\jdk-21`

### 🟡 坑 7：@Lazy + ObjectProvider<ToolCallback[]>
- **问题**：CGLIB 无法代理数组，直接 `@Lazy ToolCallback[]` 会报错
- **正确做法**：用 `ObjectProvider<ToolCallback[]>` 延迟注入

### 🟡 坑 8：LoveApp VectorStore Pipeline Bug
- **问题**：`splitDocuments` 和 `enrichedDocuments` 计算了但 `vectorStore.add(documentList)` 入库的是原始文档
- **正确做法**：`vectorStore.add(enrichedDocuments)`，已修复
- **位置**：`LoveAppVectorStoreConfig.java`

### 🟡 坑 9：iText 9 API 变更
- **问题**：`setBold()` 和 `setFontFamily()` 方法不存在
- **正确做法**：用 `setFont()` 替代 `setBold()`，用 `setFont("monospace")` 替代 `setFontFamily("monospace")`
- **位置**：`ReportGeneratorTool.java`

### 🟡 坑 10：前端 API 路径与后端不匹配
- **问题**：前端 scholar 配置 `/ai/scholar/chat`，后端实际是 `/agent/academic/chat/sse`
- **正确做法**：已修复前端路径，但以后新增接口时要前后端对齐

---

## 六、关键文件速查

### 后端核心代码

```
src/main/java/com/ry/ryaiagent/
├── agent/
│   ├── BaseAgent.java              # Agent 基类
│   ├── ReActAgent.java             # ReAct 循环
│   ├── ToolCallAgent.java          # 工具调用
│   ├── YuManus.java                # 超级智能体（待改造）
│   ├── academic/
│   │   ├── AcademicConfig.java     # 学术研究员配置（@Value 全部外化）
│   │   └── AcademicResearcherAgent.java
│   └── code/
│       ├── CodeCraftsmanConfig.java  # 代码工匠配置（@Value 全部外化）
│       └── CodeCraftsmanAgent.java
├── app/LoveApp.java                # 恋爱大师（ChatClient）
├── controller/
│   ├── AgentController.java        # 代码工匠 + 学术研究员 SSE 接口
│   └── AiController.java           # 恋爱大师 + YuManus 接口
├── rag/
│   ├── AcademicKnowledgeBase.java  # 学术知识库（含 ingestAbstract）
│   ├── AcademicVectorStoreConfig.java
│   ├── LoveAppVectorStoreConfig.java  # 已修复 pipeline bug
│   ├── LoveAppRagCustomAdvisorFactory.java
│   ├── MyTokenTextSplitter.java
│   └── MyKeywordEnricher.java
├── tool/
│   ├── CodeExecutionTool.java      # 沙箱执行
│   ├── FileReadTool.java
│   ├── FileWriteTool.java
│   ├── WebSearchTool.java
│   └── research/
│       ├── PaperSearchTool.java    # arXiv + PubMed + Semantic Scholar
│       ├── PDFParseTool.java       # PDFBox 3.0.4
│       ├── KnowledgeBaseSearchTool.java
│       └── ReportGeneratorTool.java  # iText 9 PDF 报告
└── dto/
    ├── AcademicRequest.java
    ├── AcademicResponse.java
    ├── CodeRequest.java
    └── CodeResponse.java
```

### 配置文件

```
src/main/resources/
├── application.yml              # 主配置（所有 Agent 参数外化）
├── application-local.yml        # 本地 profile（RDS 连接、API Key）
├── mcp-servers.json             # MCP Server 注册
├── logback-spring.xml           # 日志配置
├── prompts/
│   ├── code-craftsman.txt       # 代码工匠 Prompt
│   └── academic-researcher.txt  # 学术研究员 Prompt
└── db/migration/
    ├── V1__init_schema.sql
    ├── V2__add_pgvector_extension.sql
    └── V3__create_vector_tables.sql
```

### 前端核心

```
ry-ai-agent-frontend/src/
├── api/index.js                 # API 调用（含 chatWithScholar、uploadAcademicPDF）
├── views/ChatView.vue           # 主聊天页面（4 个智能体切换）
├── components/chat/
│   ├── ChatWindow.vue           # 消息展示
│   └── ChatInput.vue            # 输入框 + 文件上传（acceptFiles prop）
└── router/index.js
```

### 文档

```
docs/
├── phase4-integration-guide.md  # 联调测试用例 + 打包部署方案
├── test/academic-rag-test-report.md  # RAG 测试报告
└── design/                      # 设计文档
```

### 测试脚本

```
scripts/test/
├── academic_rag_test.py         # RAG 测试（--step build/rag/bench）
└── test_papers.json             # 10 篇测试论文数据
```

---

## 七、RDS 连接信息

```
Host:     pgm-2ze35dr08wjkom718o.rwlb.rds.aliyuncs.com
Port:     5432
Database: vector_rag
User:     academic_user
Password: Ry123+++  (YAML 中需双引号包裹)
```

IDEA 直连，无需 SSH 隧道。Python psycopg2 也可直连。

---

## 八、启动命令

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
