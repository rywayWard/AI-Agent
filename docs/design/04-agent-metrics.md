# 04 用 Prometheus 定位多智能体协作延迟

协作请求可能卡在研究、编码或写入历史。Micrometer 记录阶段耗时、首段有效回答耗时和历史保存失败，Spring Boot Actuator 将指标导出给 Prometheus。运行 ID 继续用于日志定位单次请求。

| 指标 | 维度 | 用途 |
| --- | --- | --- |
| `agent_collaboration_stage_duration_seconds` | stage、outcome | 按阶段和结果统计执行量、耗时分布 |
| `agent_collaboration_stage_first_answer_seconds` | stage | 测量各阶段开始到首段非空回答的时间 |
| `agent_collaboration_persistence_failures_total` | stage | 识别已向用户展示回答，但会话保存失败的情况 |

结果标签固定为 `success`、`failed`、`timeout` 和 `cancelled`。运行 ID、用户标识和请求文本留在指标标签之外，控制时间序列数量。阶段耗时包含创建智能体、读取历史和尝试保存。首段回答延迟从阶段开始计时，路由分类耗时未计入。

服务启动后，在默认 API 上下文中，从 `/api/actuator/prometheus` 抓取。使用具有 ADMIN 角色的有效访问令牌。公开健康端点只返回健康状态。长期抓取应在部署环境中管理凭证。

查各阶段成功请求的 P95 耗时。

```promql
histogram_quantile(0.95,
  sum by (le, stage) (
    rate(agent_collaboration_stage_duration_seconds_bucket{outcome="success"}[5m])
  )
)
```

面试演示可以先模拟一次研究超时，看 `timeout` 计数，再按运行 ID 查看对应阶段日志。定向测试通过内存指标注册表检查成功次数、首答次数、超时和持久化失败。实际抓取和真实模型耗时仍需部署环境联调。

参考 [Spring Boot Actuator 指标导出](https://docs.spring.io/spring-boot/reference/actuator/metrics.html) 和 [Prometheus 指标命名实践](https://prometheus.io/docs/practices/naming/)。
