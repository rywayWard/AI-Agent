# 豆角 AI · 多智能体应用

用户可以直接选择情感咨询、通用任务、编程或学术研究，也可以让智能助手判断任务类型。以“查找注意力机制论文并用 Python 实现”为例，研究员先整理技术方案，代码工匠再根据原始问题和研究结果生成实现。两个阶段共享一条 SSE 连接。

**技术栈**　Java 21、Spring Boot 3.4.4、Spring AI、DashScope、Reactor、PostgreSQL / pgvector、Vue 3。

## 离线验证协作逻辑

在仓库根目录用 JDK 21 和 Maven 执行。首次构建需要下载 Maven 依赖，测试不需要模型密钥、数据库、Docker 或 MCP 服务。

```shell
mvn -B -ntp "-Dtest=CollaborationFlowTest,CodeCraftsmanAgentTest" test
```

[GitHub Actions](.github/workflows/agent-contracts.yml) 在拉取请求、向 `ci/integration` 分支推送或手动触发时运行。测试报告位于 `target/surefire-reports/`。这两个测试类验证事件顺序和智能体接口，不评估模型准确率。

## CI 集成验证

2026-12-17，[GitHub Actions 运行 #1](https://github.com/rywayWard/AI-Agent/actions/runs/49993731523) 在 `ci/integration` 的提交 [6ced1a0](https://github.com/rywayWard/AI-Agent/commit/6ced1a0d6e3de64acc2fd02957c00b0b836c36bb) 上完成，5 个作业全部成功。

| 作业 | 验证内容 | 结果 |
| --- | --- | --- |
| `offline-agents` | SSE 事件生命周期、混合检索排序、工具执行策略、有界上下文、限流、模型回退与熔断、PDF API 与抽取 | 通过 |
| `postgres-migrations` | 在 PostgreSQL / pgvector 上执行迁移并检查全文检索 | 通过 |
| `redis-quota` | 多调用方共享配额及用户隔离 | 1 项集成测试通过，无失败、错误或跳过 |
| `pdf-job-delivery` | RabbitMQ 投递、去重、PostgreSQL 持久化和租约恢复 | 1 项集成测试通过，无失败、错误或跳过 |
| `package` | Maven 打包并上传 JAR 构建产物 | 通过 |

运行页面提供 `redis-integration-report`、`rabbitmq-postgres-integration-report` 两份测试报告及 `ry-ai-agent-jar` 构建产物。复现步骤与演示流程见 [Docker 联调记录与面试演示](docs/design/14-docker-integration-and-interview-demo.md)。

上述结果验证的是 Linux CI 中的离线逻辑与指定服务集成测试，不代表 Windows 本机 Docker、真实模型效果或完整浏览器/HTTP 演示已经通过。

## 一次请求如何流转

```mermaid
flowchart LR
  UI[Vue ChatView] --> R[RouterAgentController]
  R --> I{AgentRouter}
  I -->|code| C[代码工匠]
  I -->|academic| A[学术研究员]
  I -->|love| L[LoveApp]
  I -->|general 或分类失败| G[YuManusAgent]
  I -->|code+academic| F[CollaborationFlow]
  F -->|先研究| A
  F -->|验证后编码| C
  F --> S[SessionService]
  S --> P[(PostgreSQL)]
```

[前端入口](ry-ai-agent-frontend/src/views/ChatView.vue) 也支持直接选择专业智能体，跳过分类。自动模式下，[路由器](src/main/java/com/ry/ryaiagent/agent/router/AgentRouter.java) 选择预设标签，[编排器](src/main/java/com/ry/ryaiagent/agent/router/AgentOrchestrator.java) 负责实例化智能体、加载历史和组装提示词。模型输出决定路线，程序控制允许执行的阶段。

## 为什么要区分阶段结束与整轮结束

前端收到 `done` 或 `error` 就会关闭连接。如果研究员直接向页面发送结束信号，编码结果将无法送达。如果先宣布交接再检查研究输出，页面又可能显示一个没有启动的阶段。

[CollaborationFlow](src/main/java/com/ry/ryaiagent/agent/router/CollaborationFlow.java) 在每次订阅时生成独立的运行 ID，分别维护阶段状态。下图省略工具事件。

```mermaid
sequenceDiagram
    participant U as ChatView
    participant F as CollaborationFlow
    participant A as 研究员
    participant C as 代码工匠
    F->>A: 研究任务
    A-->>F: answer
    F-->>U: answer + run_id
    A-->>F: done 并结束流
    alt 有非空回答且未取消
        F->>F: 尝试保存研究结果并创建编码实例
        F-->>U: handoff
        F->>C: 原始问题和研究结果
        C-->>F: answer
        F-->>U: answer
        C-->>F: done 并结束流
        F-->>U: 校验成功后发出唯一的 done
    else 研究结果为空或流意外结束
        F-->>U: error
    end
```

| 故障场景 | 处理方式 |
| --- | --- |
| 研究输出为空、缺少 done、事件解析失败 | 返回 error，不创建编码智能体 |
| 编码实例初始化失败 | 保留已完成的研究结果，不发送 handoff |
| 编码阶段报错 | 返回 error，不保存未完成的编码回答 |
| 用户断开 | 取消上游订阅并通知活动智能体，已执行的工具操作不会回滚 |
| 保存失败 | 记录告警并继续响应，历史记录可能缺失。避免自动重跑具有文件写入等副作用的工具 |

## 怎样定位等待与失败

从协作事件读取 `run_id`，按同一值检索服务端 `runId`。结合 `stage`、`outcome` 和 `durationMs` 区分研究慢、编码慢和阶段失败。保存异常单独记录为 `persistence_failed`。运行 ID 仅用于关联日志，不能代替鉴权或请求幂等键。

环境变量 `COLLABORATION_IDLE_TIMEOUT` 默认值为 `PT120S`。计时从订阅智能体事件流开始，每个事件刷新计时。它不限制整轮总耗时，也不覆盖实例创建、历史查询或数据库保存。正在执行的外部进程仍需要独立的超时机制。

## 验证边界

[协作测试](src/test/java/com/ry/ryaiagent/agent/router/CollaborationFlowTest.java) 用可控事件流注入失败和取消。正式评估还需要真实浏览器断连、使用真实模型与业务数据库的端到端联调，以及用标注问题集测量路由准确率、首条有效回答延迟和协作完成率。当前实现校验事件和非空文本，无法判断研究结论是否正确。

设计参考包括 [Anthropic 的路由和串行工作流](https://www.anthropic.com/research/building-effective-agents)、[AG-UI 的事件模型](https://github.com/ag-ui-protocol/ag-ui) 和 [Google SRE 的延迟与错误监控](https://sre.google/sre-book/monitoring-distributed-systems/)。本项目沿用自己的 SSE 格式，未声明兼容 AG-UI。
