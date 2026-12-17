# 11 把 PDF 异步任务串到同一条 trace

HTTP 提交、定时发布和 PDF worker 可能位于不同进程。HTTP 请求结束后，线程上下文无法跟着任务继续存活。这里在任务行保存 W3C `traceparent`，将提交时的上下文带到后台发布，再通过 AMQP 消息头交给 worker。

```text
HTTP 提交 span
    → PostgreSQL trace_parent
    → RabbitMQ producer span
    → AMQP traceparent
    → PDF worker consumer span
```

启用方式为 `APP_TRACING_ENABLED=true`。本地演示可设置 `APP_TRACE_SAMPLE_RATE=1.0`，并把 `APP_OTLP_TRACE_ENDPOINT` 指向已授权的 Collector HTTP 接收地址。默认地址是 `http://localhost:4318/v1/traces`，默认关闭链路导出。

| 设计 | 作用 |
| --- | --- |
| 持久化 trace parent | 调度器重启后仍可关联提交请求。V8 允许已有任务的字段为空 |
| Producer 与 Consumer span | 分别观察发布确认和 worker 处理。重新投递时产生新的 producer span |
| 只传播 traceparent | 不转发 baggage、账号、PDF 内容、原文件名或鉴权信息 |
| 指标继续低基数 | 阶段耗时趋势用 Prometheus，单次调用定位用 trace |

内存 OpenTelemetry exporter 测试在三个独立上下文中重建链路，检查 trace ID 和父子 span ID，另测无法解析的头字段。RabbitMQ 真实传输与 OTLP Collector 抓取仍需部署验证。

面试时可以从排队等待入手。若 HTTP 已快速返回，trace 的时间轴还能显示延迟发生在第一次发布前、消息排队期间，还是 worker 已取得任务之后。

参考 [Spring Boot 3.4 Tracing](https://docs.spring.io/spring-boot/3.4/reference/actuator/tracing.html) 和 [W3C Trace Context](https://www.w3.org/TR/trace-context/)。
