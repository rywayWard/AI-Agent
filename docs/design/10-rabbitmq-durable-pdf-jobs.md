# 10 RabbitMQ 持久化 PDF 异步任务

学术 PDF 文本提取可以作为后台任务提交。HTTP 接口落库后返回任务 ID，浏览器关闭后任务仍可处理。客户端再次登录后可用原 ID 查询结果，不需要保持 SSE 连接。

```mermaid
sequenceDiagram
    participant C as 学术客户端
    participant P as PostgreSQL
    participant R as 发布任务
    participant M as RabbitMQ
    participant W as PDF Worker
    C->>P: 提交 PDF 并持久化任务
    P-->>C: 202 与状态地址
    R->>P: 领取待投递任务
    R->>M: 发送持久消息，内容为任务 ID
    M-->>R: Publisher confirm
    M->>W: 投递任务 ID
    W->>P: 原子领取，生成尝试次数和租约
    W->>P: 按领取次数条件更新结果
    W-->>M: 方法成功返回后 ACK
    C->>P: 按任务 ID 与登录用户查询
```

## 如何使用

1. 设置 `DEV_POSTGRES_PASSWORD`，执行 `docker compose -f compose.dev.yml --profile jobs up -d`。
2. 启动应用时设置 `PDF_JOBS_ENABLED=true`、`SPRING_RABBITMQ_USERNAME=pdf_jobs`、`SPRING_RABBITMQ_PASSWORD` 为 Compose 中的开发密码。应用的数据库配置与开发 PostgreSQL 一致。
3. 登录后用 Bearer JWT 提交 `POST /api/academic/pdf-jobs`，multipart 字段为 `file`。可传 UUID 格式的 `Idempotency-Key`，重试时复用同一个值。
4. 用同一账号请求 `GET /api/academic/pdf-jobs/{id}`。状态按 `QUEUED → RUNNING → SUCCEEDED/FAILED` 变化，成功时返回页数与文本。其他账号查询同一 ID 返回 404。

## 设计与故障处理

| 场景 | 处理 |
| --- | --- |
| 客户端重复提交 | 以调用者和请求键做唯一约束。同内容返回同任务，换内容使用同键时返回 409 |
| PostgreSQL 已落库，RabbitMQ 暂不可用 | 任务行同时承担待发布记录的职责，后台稍后重投。发布确认和未路由回执独立检查 |
| 重复投递 | 已完成的任务或租约有效的任务无法再次领取。数据库控状态，消息只传 UUID |
| worker 在写结果前退出 | 五分钟租约到期后可重新领取，最多三次。提交结果时校验领取次数，旧 worker 无法覆盖新结果 |
| PDF 损坏、加密、无文本或超上限 | 返回稳定的失败码，立即终止该任务。上限为 1 MiB、100 页、100,000 个 UTF-16 代码单元 |
| 原件与结果 | 终态清除数据库原件，结果保存约七天。任务只执行文本提取，PDF 入库和 OCR 使用独立流程 |

系统按至少一次投递来设计。队列和消息持久化可以覆盖 broker 重启后的恢复场景，应用通过幂等领取控制重复投递。开发环境使用单实例 broker 和持久卷，跨节点高可用需要独立部署策略。

## 验证与面试讲解

离线测试覆盖 PDF 提取、非法文件、返回 202 和轮询地址。真实服务用例配置在 GitHub Actions，覆盖已确认投递、不可路由回执、重复发送、按用户查询和租约恢复。也可以使用专用测试库与 broker，在测试环境设置 `RUN_PDF_JOB_INTEGRATION=true` 后运行 `mvn -B -ntp "-Dtest=PdfJobIntegrationTest" test`。测试会创建任务表和固定队列，使用空白专用测试服务。

面试可沿着两个故障点讲。一是提交成功后 MQ 不可用，任务已在数据库，等待重投。二是 worker 写回后 ACK 丢失，重新收到消息时无法领取终态任务。发布确认、消费 ACK 和任务幂等分别处理不同故障。

参考 [RabbitMQ 发布确认与消费确认](https://www.rabbitmq.com/docs/confirms)、[Spring AMQP RabbitTemplate](https://docs.spring.io/spring-amqp/reference/amqp/template.html) 和 [PostgreSQL SELECT 锁定子句](https://www.postgresql.org/docs/current/sql-select.html)。
