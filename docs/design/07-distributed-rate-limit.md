# 07 用 Redis 在多实例之间共享配额

用户请求可能落到不同后端副本。单机计数会让每个副本分别发放一份额度。配置 Redis 后，两个副本读取同一个用户计数键，Lua 将检查、扣减和过期时间设置放在一次原子执行中。

| 场景 | 响应 |
| --- | --- |
| 首次请求 | 创建计数键并设置 60 秒有效期 |
| 窗口内还有额度 | 增加计数并放行 |
| 额度已用完 | HTTP 429，`Retry-After` 取自剩余有效期 |
| Redis 不可用 | HTTP 503，短时拒绝，避免不同副本各自放行。可用性由 Redis 部署策略保障 |
| 本地开发 | 默认用 Caffeine 保存固定窗口计数，限制缓存大小并回收闲置键 |

部署 Redis 模式时，在同一环境的所有副本设置 `RATE_LIMIT_BACKEND=redis`、相同的 `RATE_LIMIT_REDIS_PREFIX` 和相同的额度。连接使用 Spring Boot 的 `SPRING_DATA_REDIS_HOST`、`SPRING_DATA_REDIS_PORT` 等配置。建议设置较短的 Redis 连接和命令超时。生产可按健康检查策略启用 `RATE_LIMIT_REDIS_HEALTH_ENABLED=true`。

固定窗口易于解释和观察，但窗口交界可以短时集中放行，适合约束日常请求成本。需要平滑突发流量时，可以结合网关或改用滑动窗口。Caffeine 本地计数可能在达到容量上限时提前被淘汰，因此多副本生产环境应显式启用 Redis。

集成用例对真实 Redis 发送并发请求，断言两个调用方合计只放行四次，并验证用户隔离。CI 使用 Redis 服务容器。本机运行需准备 6379 端口上的 Redis 并设置 `RUN_REDIS_TEST=true`。
