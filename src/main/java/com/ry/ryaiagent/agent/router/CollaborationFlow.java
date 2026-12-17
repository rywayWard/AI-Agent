package com.ry.ryaiagent.agent.router;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ry.ryaiagent.agent.BaseAgent;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** One subscription owns one run. Only the workflow may publish a terminal event. */
@Slf4j
final class CollaborationFlow {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String RESEARCH = "academic_researcher";
    private static final String CODE = "code_craftsman";

    record Answer(String source, String content, int step) {}

    private final Duration idleTimeout;
    private final Consumer<Answer> save;
    private final MeterRegistry metrics;

    CollaborationFlow(Duration idleTimeout, Consumer<Answer> save, MeterRegistry metrics) {
        this.idleTimeout = idleTimeout;
        this.save = save;
        this.metrics = metrics;
    }

    Flux<ServerSentEvent<String>> run(Supplier<BaseAgent> researcher, String question,
                                      Supplier<BaseAgent> programmer, Function<String, String> codePrompt) {
        return Flux.defer(() -> {
            String runId = UUID.randomUUID().toString();
            return stage(runId, RESEARCH, researcher, question, report ->
                    stage(runId, CODE, programmer, codePrompt.apply(report), null));
        });
    }

    private Flux<ServerSentEvent<String>> stage(String id, String source, Supplier<BaseAgent> factory,
                                                String prompt, Function<String, Flux<ServerSentEvent<String>>> next) {
        long start = System.nanoTime();
        return Flux.defer(() -> {
            BaseAgent agent = factory.get();
            var state = new StageState();
            Flux<ServerSentEvent<String>> events = Flux.defer(() -> agent.runFlux(prompt))
                    .doOnCancel(() -> agent.setCancelled(true))
                    .timeout(idleTimeout)
                    .handle((raw, sink) -> {
                        ObjectNode node = state.accept(raw);
                        if (node != null) {
                            if (!state.firstAnswerRecorded && "answer".equals(node.path("type").asText())
                                    && !node.path("content").asText().isBlank()) {
                                state.firstAnswerRecorded = true;
                                metrics.timer("agent.collaboration.stage.first.answer", "stage", source)
                                        .record(Duration.ofNanos(System.nanoTime() - start));
                            }
                            sink.next(event(node, source, id));
                        }
                    });
            if (CODE.equals(source)) {
                events = Flux.just(event(message("handoff", "学术研究完成，开始编码实现"), source, id))
                        .concatWith(events);
            }
            return events.doOnCancel(() -> recordStage(id, source, start, "cancelled"))
                    .concatWith(Flux.defer(() -> {
                        if (agent.isCancelled()) return Flux.error(new StageFailure("任务已取消"));
                        if (state.done == null) return Flux.error(new StageFailure("智能体响应提前中断"));
                        String result = state.output.toString();
                        if (result.isBlank()) return Flux.error(new StageFailure("智能体没有返回有效答案"));
                        try {
                            save.accept(new Answer(source, result, state.step));
                        } catch (RuntimeException ex) {
                            metrics.counter("agent.collaboration.persistence.failures", "stage", source).increment();
                            log.warn("runId={} stage={} persistence_failed={}", id, source, ex.getClass().getSimpleName());
                        }
                        recordStage(id, source, start, "success");
                        return next == null ? Flux.just(event(state.done, source, id)) : next.apply(result);
                    }));
        }).onErrorResume(ex -> {
            recordStage(id, source, start, ex instanceof TimeoutException ? "timeout" : "failed");
            String reason = ex instanceof StageFailure ? ex.getMessage()
                    : ex instanceof TimeoutException ? "智能体响应超时" : "智能体服务暂不可用";
            return Flux.just(event(message("error", reason), source, id));
        });
    }

    private void recordStage(String id, String source, long start, String outcome) {
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        metrics.timer("agent.collaboration.stage.duration", "stage", source, "outcome", outcome).record(elapsed);
        log.info("runId={} stage={} outcome={} durationMs={}", id, source, outcome,
                elapsed.toMillis());
    }

    private static ObjectNode message(String type, String content) {
        return JSON.createObjectNode().put("type", type).put("content", content).put("step", 0);
    }

    private static ServerSentEvent<String> event(ObjectNode node, String source, String id) {
        node.put("agent_source", source).put("run_id", id);
        return ServerSentEvent.<String>builder().event("message").data(node.toString()).build();
    }

    private static final class StageState {
        final StringBuilder output = new StringBuilder();
        ObjectNode done;
        int step;
        boolean firstAnswerRecorded;

        // Hold the terminal event until the publisher completes and the answer passes validation.
        ObjectNode accept(String raw) {
            ObjectNode node;
            try {
                node = (ObjectNode) JSON.readTree(raw);
            } catch (com.fasterxml.jackson.core.JsonProcessingException | ClassCastException invalid) {
                throw new StageFailure("智能体事件格式异常");
            }
            if (node == null || !node.path("type").isTextual() || node.path("type").asText().isBlank()) {
                throw new StageFailure("智能体事件格式异常");
            }
            String type = node.get("type").textValue();
            if (done != null && !"done".equals(type)) throw new StageFailure("阶段结束后收到异常事件");
            switch (type) {
                case "error" -> throw new StageFailure("智能体执行失败");
                case "done" -> {
                    done = node;
                    return null;
                }
                case "answer" -> {
                    if (!node.path("content").isTextual()) throw new StageFailure("回答内容格式异常");
                    step = node.path("step").asInt();
                    output.append(node.get("content").textValue());
                }
            }
            return node;
        }
    }

    private static final class StageFailure extends RuntimeException {
        StageFailure(String reason) {
            super(reason);
        }
    }
}
