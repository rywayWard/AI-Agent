# 09 可复现开发环境与交付检查

本地 Compose 只启动 PostgreSQL/pgvector 和 Redis。它们绑定到环回地址，可供宿主机上的 Spring Boot 使用。数据库用命名卷保留数据。旧有应用部署配置负责完整的容器部署。

配置 `DEV_POSTGRES_PASSWORD` 后，从仓库根目录运行 `docker compose -f compose.dev.yml up -d`。应用侧令 `DB_PASSWORD` 与数据库密码一致。启用分布式配额时设置 `RATE_LIMIT_BACKEND=redis`。本地数据卷仅用于开发，数据库密码不会写到 Compose 文件。

| CI 检查 | 作用 |
| --- | --- |
| Java 定向测试 | 验证流式协议、检索融合、工具策略、上下文窗口和分类降级 |
| Redis 服务容器 | 验证多个调用方共享原子配额 |
| pgvector 服务容器 | 执行数据库迁移脚本，验证带会话范围的关键词匹配 |
| JAR 构建产物 | 通过检查后由 CI 上传可执行 JAR，供后续部署使用 |

生产发布仍需要真实凭证、部署环境和发布授权。面试时可以从 GitHub PR 的门禁讲到数据库迁移、应用产物和配置管理，再解释哪些用例需要真实服务。
