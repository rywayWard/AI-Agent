# 第四阶段：集成、配置、联调文档

> 本文档仅覆盖本地开发验证场景，云服务器部署方案附后但标注"暂不执行"。

---

## 一、全链路手工联调测试用例清单

### 前置条件

- [ ] 后端启动成功：`mvnw.cmd compile` + IDEA 运行 `RyAiAgentApplication`，端口 8123
- [ ] 前端启动成功：`cd ry-ai-agent-frontend && npm.cmd run dev`，端口 5173
- [ ] RDS PostgreSQL 连接正常：`pgm-2ze35dr08wjkom718o.rwlb.rds.aliyuncs.com:5432/vector_rag`
- [ ] DashScope API Key 有效：`sk-5aa9...`

---

### 1. 代码工匠 Agent

| # | 用例名称 | 操作步骤 | 预期结果 | 验证点 |
|---|---------|---------|---------|--------|
| CC-01 | 基础代码生成 | 发送"用 Python 写一个冒泡排序" | Agent 返回 Python 代码并执行 | thinking → tool_call(writeFile) → tool_call(executeCode) → answer |
| CC-02 | 代码执行反馈 | 发送"计算 1 到 100 的和" | 返回 5050 | tool_result 包含正确输出 |
| CC-03 | 代码调试 | 发送"这段代码有 bug：def add(a,b): return a-b，请修复" | 识别 bug 并修复 | 应调用 writeFile 修改后 executeCode |
| CC-04 | 文件上传+读取 | 先上传文件 → 发送"读取 test.py 并优化" | Agent 读取并优化上传的代码 | 上传接口返回 success=true |
| CC-05 | SSE 事件流完整 | 发送任意代码请求 | 收到完整事件序列 | step → thinking → tool_call → tool_result → answer → done |
| CC-06 | 多轮对话 | 连续发送 2 个相关代码请求 | 第二轮能理解上下文 | Agent 状态隔离（每次新建实例） |
| CC-07 | 工具开关验证 | 配置 `file-read-enabled: false` → 发送"读取文件" | Agent 不调用 readFile | 检查日志确认工具未注册 |

### 2. 学术研究员 Agent

| # | 用例名称 | 操作步骤 | 预期结果 | 验证点 |
|---|---------|---------|---------|--------|
| AR-01 | 基础 RAG 问答 | 发送"Transformer 的 self-attention 机制是什么" | 基于本地知识库回答 | searchKnowledgeBase 被优先调用 |
| AR-02 | 外部论文搜索 | 发送"最新的 LLM 推理优化方法" | 调用 searchPapers 搜索 arXiv/PubMed/Semantic Scholar | 返回 citationCount > 0 的论文 |
| AR-03 | PDF 上传 | 上传一篇论文 PDF → 发送"分析这篇论文" | Agent 解析 PDF 并入库 | parsePDF 被调用，knowledge base 新增论文 |
| AR-04 | PDF 报告导出 | 发送"生成关于 Transformer 的综述报告" | Agent 调用 generateReport 生成 PDF | 报告文件在工作目录下生成 |
| AR-05 | 知识库统计 | GET `/api/agent/academic/stats` | 返回 totalChunks 和 uniquePapers | JSON 格式正确 |
| AR-06 | 搜索结果自动缓存 | 发送"RAG 检索增强" → 再次发送相同问题 | 第二次直接命中本地知识库 | 日志显示 "cached X new" |
| AR-07 | 引用数据验证 | 发送"搜索 Attention Is All You Need" | 返回 citationCount > 90000 | Semantic Scholar 引用数正常 |
| AR-08 | 证据等级标注 | 检查返回的论文元数据 | arXiv=证据B级，PubMed=证据A级 | evidenceLevel 字段正确 |

### 3. 恋爱大师 Agent

| # | 用例名称 | 操作步骤 | 预期结果 | 验证点 |
|---|---------|---------|---------|--------|
| LA-01 | 单身篇问答 | 发送"怎么认识新朋友" | 基于"单身篇"知识库回答 | RAG 检索 status=单身 |
| LA-02 | 恋爱篇问答 | 发送"吵架了怎么和好" | 基于"恋爱篇"知识库回答 | RAG 检索 status=恋爱 |
| LA-03 | 已婚篇问答 | 发送"如何维持婚姻新鲜感" | 基于"已婚篇"知识库回答 | RAG 检索 status=已婚 |
| LA-04 | 分块效果验证 | 发送长问题 | 检查 PGVector 中的分块数量 | 文档已切分（非原始大块） |

### 4. YuManus 超级智能体

| # | 用例名称 | 操作步骤 | 预期结果 | 验证点 |
|---|---------|---------|---------|--------|
| YM-01 | 基础对话 | 发送"帮我搜索一下 Spring AI 的最新版本" | 自主选择工具 | 调用 webSearch 工具 |
| YM-02 | 多步骤任务 | 发送"搜索 Python 快速排序实现并执行" | 多步骤完成 | readFile → executeCode |

### 5. 跨模块联调

| # | 用例名称 | 操作步骤 | 预期结果 | 验证点 |
|---|---------|---------|---------|--------|
| INT-01 | 多 Agent 并发 | 同时打开代码工匠和学术研究员页面 | 两个 Agent 独立工作 | 状态隔离、无互相干扰 |
| INT-02 | 数据库连接池 | 连续发送 10 个请求 | HikariCP 无连接泄漏 | 日志无连接超时错误 |
| INT-03 | Flyway 迁移 | 删除所有表 → 重启应用 | 自动重建所有表 | V1/V2/V3 迁移成功执行 |
| INT-04 | API 文档 | 访问 `http://localhost:8123/api/swagger-ui.html` | Knife4j 页面正常 | 所有 Agent 接口可见 |

---

## 二、日志配置与基础监控说明

### 2.1 日志配置

在 `src/main/resources/logback-spring.xml` 中配置（需要创建）：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration>
    <include resource="org/springframework/boot/logging/logback/defaults.xml"/>

    <!-- 控制台输出 -->
    <appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
        <encoder>
            <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n</pattern>
            <charset>UTF-8</charset>
        </encoder>
    </appender>

    <!-- 滚动文件输出 -->
    <appender name="FILE" class="ch.qos.logback.core.rolling.RollingFileAppender">
        <file>${LOG_PATH:-logs}/ry-ai-agent.log</file>
        <rollingPolicy class="ch.qos.logback.core.rolling.TimeBasedRollingPolicy">
            <fileNamePattern>logs/ry-ai-agent.%d{yyyy-MM-dd}.log</fileNamePattern>
            <maxHistory>30</maxHistory>
            <totalSizeCap>1GB</totalSizeCap>
        </rollingPolicy>
        <encoder>
            <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n</pattern>
            <charset>UTF-8</charset>
        </encoder>
    </appender>

    <!-- Agent 专用日志 -->
    <appender name="AGENT_FILE" class="ch.qos.logback.core.rolling.RollingFileAppender">
        <file>${LOG_PATH:-logs}/agent.log</file>
        <rollingPolicy class="ch.qos.logback.core.rolling.TimeBasedRollingPolicy">
            <fileNamePattern>logs/agent.%d{yyyy-MM-dd}.log</fileNamePattern>
            <maxHistory>30</maxHistory>
        </rollingPolicy>
        <encoder>
            <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n</pattern>
        </encoder>
    </appender>

    <!-- Agent 包日志级别 -->
    <logger name="com.ry.ryaiagent.agent" level="INFO" additivity="false">
        <appender-ref ref="AGENT_FILE"/>
        <appender-ref ref="CONSOLE"/>
    </logger>

    <!-- RAG 检索日志 -->
    <logger name="com.ry.ryaiagent.rag" level="INFO" additivity="false">
        <appender-ref ref="AGENT_FILE"/>
        <appender-ref ref="CONSOLE"/>
    </logger>

    <!-- Spring AI 框架日志 -->
    <logger name="org.springframework.ai" level="WARN"/>

    <!-- HikariCP 连接池日志 -->
    <logger name="com.zaxxer.hikari" level="INFO"/>

    <!-- Flyway 迁移日志 -->
    <logger name="org.flywaydb" level="INFO"/>

    <root level="INFO">
        <appender-ref ref="CONSOLE"/>
        <appender-ref ref="FILE"/>
    </root>
</configuration>
```

### 2.2 基础监控说明

**本地开发阶段**，通过以下方式监控：

| 监控项 | 方式 | 说明 |
|--------|------|------|
| 应用健康 | `GET /api/actuator/health` | Spring Boot Actuator（需添加依赖） |
| 数据库连接 | HikariCP 日志 | 连接获取/超时/泄漏告警 |
| Agent 执行 | SSE 事件流 | 浏览器 DevTools Network 面板 |
| 向量检索 | `com.ry.ryaiagent.rag` 日志 | 检索耗时、召回数量 |
| 外部 API 调用 | `com.ry.ryaiagent.tool` 日志 | arXiv/PubMed/Semantic Scholar 响应时间 |
| 知识库统计 | `GET /api/agent/academic/stats` | 文档数量和论文数量 |

**生产环境**建议接入：
- Prometheus + Grafana（指标采集）
- ELK / Loki（日志聚合）
- Spring Boot Admin（应用管理）

---

## 三、后端打包 & 前端构建部署方案

> ⚠️ **以下操作仅适用于云服务器部署场景，本地开发阶段无需执行。**

### 3.1 后端打包

```bash
# 打包（跳过测试）
mvn clean package -DskipTests

# 产物位置
ls target/ry-ai-agent-0.0.1-SNAPSHOT.jar

# 运行
java -jar target/ry-ai-agent-0.0.1-SNAPSHOT.jar \
  --spring.profiles.active=prod \
  --DASHSCOPE_API_KEY=your-key \
  --DB_PASSWORD=your-password
```

### 3.2 前端构建

```bash
cd ry-ai-agent-frontend

# 安装依赖
npm install

# 构建
npm run build

# 产物位置
ls dist/

# 部署到 Nginx（仅云部署）
# cp -r dist/* /usr/share/nginx/html/
# nginx -s reload
```

### 3.3 本地开发启动

```bash
# 后端（IDEA 直接运行 RyAiAgentApplication，或命令行）
cd D:\WorkBuddy\ry-ai-agent
.\mvnw.cmd spring-boot:run

# 前端
cd ry-ai-agent-frontend
npm.cmd run dev
```

---

## 四、Flyway 版本化迁移脚本说明

| 版本 | 文件 | 内容 |
|------|------|------|
| V1 | `V1__init_schema.sql` | 创建 agent_session + session_message 表 |
| V2 | `V2__add_pgvector_extension.sql` | 启用 pgvector + pgcrypto 扩展 |
| V3 | `V3__create_vector_tables.sql` | 创建 love_app_vectors + academic_vectors 表 |

**注意事项**：
- Flyway 启用 `baseline-on-migrate: true`，首次运行时如果表已存在，会自动跳过
- RDS 已有表不需要手动删除，Flyway 会检测
- 迁移脚本只允许添加，不允许修改已执行的版本

---

## 五、配置项速查表

| 配置路径 | 默认值 | 说明 |
|---------|--------|------|
| `app.agent.sse-timeout` | 300000 | SSE 连接超时（毫秒） |
| `app.code-craftsman.temperature` | 0.3 | 代码工匠温度（低=更精确） |
| `app.code-craftsman.max-steps` | 10 | 代码工匠最大步骤 |
| `app.code-craftsman.model` | qwen-plus | 代码工匠模型 |
| `app.code-craftsman.docker.enabled` | false | Docker 沙箱（本地用 ProcessBuilder） |
| `app.academic-researcher.temperature` | 0.5 | 学术研究员温度 |
| `app.academic-researcher.max-steps` | 15 | 学术研究员最大步骤 |
| `app.academic-researcher.model` | qwen-plus | 学术研究员模型 |
| `app.academic-researcher.vector-store.similarity-threshold` | 0.7 | 向量检索相似度阈值 |
| `app.academic-researcher.vector-store.top-k` | 5 | 向量检索返回数量 |
| `app.love-app.rag.similarity-threshold` | 0.5 | 恋爱大师 RAG 相似度阈值 |
| `app.love-app.rag.top-k` | 3 | 恋爱大师 RAG 返回数量 |
| `app.love-app.vector-store.clean-on-start` | true | 启动时清空恋爱大师向量表 |
