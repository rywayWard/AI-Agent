# 14 Docker 联调记录与面试演示

## 本机验证记录

| 检查项 | 结果 |
| --- | --- |
| Docker Desktop 启动 | 已尝试通过程序和 CLI 启动。后台日志明确报告 `DockerDesktop/Wsl/NotInstalled`，Linux 引擎未启动 |
| 操作系统组件 | 自动审批拒绝了 WSL 安装命令，因为它会改动 Windows 系统组件且可能需要重启。依据用户选择，未继续修改 Windows |
| 联调脚本静态验证 | `-ValidateOnly` 已通过。Docker Compose 展开出 PostgreSQL、RabbitMQ、Redis，测试用数据库名与两项服务的账号配置已核对 |
| PostgreSQL 迁移与 FTS | 待实际运行 |
| RabbitMQ 持久投递与任务恢复 | 待实际运行 |
| Redis 多调用方共享配额 | 待实际运行 |

Docker 的 WSL 后端要求请见 [Docker Desktop WSL 2 后端文档](https://docs.docker.com/desktop/features/wsl/)。

## GitHub Actions 联调记录

| 项目 | 当前证据 |
| --- | --- |
| Linux runner 与工作流 | YAML 解析通过，确认存在 Redis、pgvector 迁移和 RabbitMQ/PostgreSQL 三个服务任务 |
| 集成测试通过条件 | 已用本地 XML 样例验证报告检查。成功报告通过，跳过、空报告、失败和错误报告均被拒绝 |
| GitHub 远端执行 | 2026-12-17，[运行 #1](https://github.com/rywayWard/AI-Agent/actions/runs/49993731523) 在 `ci/integration` 的 [6ced1a0](https://github.com/rywayWard/AI-Agent/commit/6ced1a0d6e3de64acc2fd02957c00b0b836c36bb) 上完成，5 个作业全部成功 |
| PostgreSQL 迁移及全文检索 | [postgres-migrations](https://github.com/rywayWard/AI-Agent/actions/runs/49993731523/job/154103287944) 通过迁移与全文检索 SQL 检查（不使用 Surefire 计数） |
| Redis 共享配额 | [redis-quota](https://github.com/rywayWard/AI-Agent/actions/runs/49993731523/job/154103287804) 执行 1 项集成测试，失败 0、错误 0、跳过 0；报告检查通过 |
| RabbitMQ 投递与 PostgreSQL 持久化 | [pdf-job-delivery](https://github.com/rywayWard/AI-Agent/actions/runs/49993731523/job/154103287313) 执行 1 项集成测试，失败 0、错误 0、跳过 0；报告检查通过 |
| 可复查产物 | 运行页面提供两份 Surefire 报告 `redis-integration-report`、`rabbitmq-postgres-integration-report` 和 JAR `ry-ai-agent-jar` |

向 `ci/integration` 推送待测提交会由分支推送事件启动 `Agent stream contracts`。工作流也保留 PR 触发和手动运行。手动触发要求工作流已在默认分支，可参考 [GitHub Actions 手动运行文档](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow)。

运行后在同一个 Actions 记录下检查 `redis-quota`、`postgres-migrations` 和 `pdf-job-delivery`。前者和后者会在任务摘要列出实际执行、跳过、失败和错误数量，并提供对应 Surefire XML。迁移任务以 PostgreSQL 日志中的迁移执行和全文检索检查结果为准。更新这份记录时应填写运行链接、提交 SHA、作业状态与执行数量。

## 在 Docker 引擎可用后运行

从仓库根目录打开 PowerShell。

```powershell
.\scripts\verify-docker-integration.ps1 -ValidateOnly
.\scripts\verify-docker-integration.ps1
```

脚本会在独立的 Compose 项目中启动三个服务，等待健康检查完成，再运行以下检查。

1. 在单独的数据库执行全部迁移和 PostgreSQL 全文检索样例。
2. 打开 `RUN_PDF_JOB_INTEGRATION`，验证 RabbitMQ 的不可路由回执、确认投递、任务结果持久化、租约恢复和过期 worker 的写回保护。
3. 打开 `RUN_REDIS_TEST`，让两个调用方并发请求同一个用户配额，核对放行总数和用户隔离。
4. 校验两份 Surefire XML，只有两项真实服务测试都执行且通过，才打印成功。

本地 5432、5672、6379 必须空闲。临时服务只监听环回地址，账号和密码专用于本地测试。脚本默认清理为本次测试创建的容器和数据卷。`-KeepServices` 会保留它们用于排查。提前占用端口的服务不会被停止。

如果保留了服务，使用脚本屏幕上显示的项目名称清理。以下命令只能用于该次临时测试项目。

```powershell
$env:DEV_POSTGRES_PASSWORD = 'pdf_jobs'
$env:DEV_RABBITMQ_PASSWORD = 'pdf_jobs'
$project = Read-Host '输入脚本显示的临时项目名'
docker compose --project-name $project --profile jobs -f compose.dev.yml -f scripts/compose.integration.yml down --volumes
```

## 面试演示顺序

**1. 先用自动化结果解释测试覆盖。** 先打开 GitHub Actions 运行 #1 中两份集成测试报告；本地 Docker 恢复后可运行脚本，并在 `target/surefire-reports` 查看本地复现结果。重点展示同一个任务经过 RabbitMQ 落到数据库、旧 worker 无法覆盖新结果，以及两个调用方合计只拿到四次 Redis 配额。讲解时把成功判定和日志区分开。

**2. 用开发环境展示真实 HTTP 流程。** 联调脚本结束并清理测试端口后，用 `compose.dev.yml` 的 jobs profile 启动开发环境。先配置 `DEV_POSTGRES_PASSWORD`，再运行 `docker compose -f compose.dev.yml --profile jobs up -d --wait`。启动应用时配置对应的 `DB_PASSWORD`、`PDF_JOBS_ENABLED=true`、RabbitMQ 账号和密码，并使用已有的有效模型与登录配置。

登录后，携带 Bearer JWT 向 `POST /api/academic/pdf-jobs` 提交一份小型文本 PDF。展示 `202` 和响应的 `Location`，再按该地址轮询，直到 `SUCCEEDED` 并显示页数和抽取文本。复用原 `Idempotency-Key` 和原文件时应得到同一任务 ID。换另一个登录用户查询应返回 `404`。

**3. 讲一个断线后的恢复故事。** 告诉面试官客户端断开不会取消已持久化的 PDF 任务。可以用测试里的租约过期场景解释 worker 崩溃恢复，再用第 11 份文档说明如何通过 trace 区分发布和处理阶段。如有可用 OTLP Collector，再展示同一 trace 下的 producer 与 consumer span。

当前可展示的是脚本配置校验、通过的离线测试和上述 Linux CI 真实服务联调结果。Windows 本机 Docker 联调仍待引擎恢复后运行，完整 HTTP 流程与现场演示仍是待执行步骤，不能用云端测试结果替代。
