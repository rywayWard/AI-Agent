package com.ry.ryaiagent.agent.router;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ry.ryaiagent.agent.BaseAgent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CollaborationFlowTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ANSWER = "{\"type\" : \"answer\",\"content\":\"报告\",\"step\":2}";
    private static final String DONE = "{\"type\":\"done\",\"step\":2}";
    private final List<CollaborationFlow.Answer> saved = new ArrayList<>();
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final CollaborationFlow flow = new CollaborationFlow(Duration.ofSeconds(2), saved::add, metrics);

    private static class Stub extends BaseAgent {
        final Flux<String> events;
        String prompt;

        Stub(Flux<String> events) { this.events = events; }
        public String step() { throw new AssertionError(); }
        public Flux<String> runFlux(String prompt) {
            this.prompt = prompt;
            return events;
        }
    }

    private List<JsonNode> read(Flux<ServerSentEvent<String>> stream) {
        return stream.map(e -> {
            try {
                return JSON.readTree(e.data());
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        }).collectList().block(Duration.ofSeconds(4));
    }

    private List<String> types(List<JsonNode> nodes) {
        return nodes.stream().map(n -> n.path("type").asText()).toList();
    }

    @Test
    void stagesShareIdButSubscriptionsAreIsolated() {
        var code = new Stub(Flux.just(ANSWER, DONE, DONE));
        var stream = flow.run(() -> new Stub(Flux.just(
                "{\"type\":\"tool_result\",\"detail\":\"x\"}", ANSWER, ANSWER, DONE)),
                "研究", () -> code, report -> "实现" + report);
        var events = read(stream);
        assertEquals(List.of("tool_result", "answer", "answer", "handoff", "answer", "done"), types(events));
        assertEquals("x", events.getFirst().get("detail").asText());
        assertEquals("实现报告报告", code.prompt);
        assertEquals("code_craftsman", events.get(3).get("agent_source").asText());
        assertEquals(List.of("academic_researcher", "code_craftsman"),
                saved.stream().map(CollaborationFlow.Answer::source).toList());
        var id = events.getFirst().get("run_id").asText();
        assertTrue(events.stream().allMatch(n -> id.equals(n.get("run_id").asText())));
        assertNotEquals(id, read(stream).getFirst().get("run_id").asText());
        assertEquals(2, metrics.get("agent.collaboration.stage.first.answer")
                .tag("stage", "academic_researcher").timer().count());
        assertEquals(2, metrics.get("agent.collaboration.stage.duration")
                .tags("stage", "code_craftsman", "outcome", "success").timer().count());
    }

    @ParameterizedTest
    @ValueSource(strings = {DONE, "invalid", "{}", "{\"type\":\"error\",\"content\":\"secret\"}",
            "{\"type\":\"answer\",\"content\":\"  \"}"})
    void invalidResearchNeverStartsCode(String data) {
        var events = read(flow.run(() -> new Stub(Flux.just(data, DONE)), "q",
                () -> fail("unexpected handoff"), s -> s));
        assertEquals("error", types(events).getLast());
        assertFalse(events.toString().contains("secret"));
        assertTrue(saved.isEmpty());
    }

    @Test
    void missingDoneDoesNotCommitPartialOutput() {
        var events = read(flow.run(() -> new Stub(Flux.just(ANSWER)), "q", () -> fail(), s -> s));
        assertEquals(List.of("answer", "error"), types(events));
        assertTrue(saved.isEmpty());
    }

    @Test
    void failedCodeInitializationDoesNotAnnounceHandoff() {
        var events = read(flow.run(() -> new Stub(Flux.just(ANSWER, DONE)), "q",
                () -> { throw new IllegalStateException("secret"); }, s -> s));
        assertEquals(List.of("answer", "error"), types(events));
        assertFalse(events.toString().contains("secret"));
        assertEquals(1, saved.size());
    }

    @Test
    void codeFailureKeepsResearchOnly() {
        var events = read(flow.run(() -> new Stub(Flux.just(ANSWER, DONE)), "q",
                () -> new Stub(Flux.error(new IllegalStateException())), s -> s));
        assertEquals(List.of("answer", "handoff", "error"), types(events));
        assertEquals(1, saved.size());
    }

    @Test
    void disconnectCancelsActiveAgent() {
        var research = new Stub(Flux.never());
        var sub = flow.run(() -> research, "q", () -> fail(), s -> s).subscribe();
        sub.dispose();
        assertTrue(research.isCancelled());
        assertTrue(saved.isEmpty());
    }

    @Test
    void cancelWhileCodingKeepsCompletedResearch() {
        var research = new Stub(Flux.just(ANSWER, DONE));
        var code = new Stub(Flux.never());
        var sub = flow.run(() -> research, "q", () -> code, s -> s).subscribe();
        sub.dispose();
        assertTrue(code.isCancelled());
        assertFalse(research.isCancelled());
        assertEquals(1, saved.size());
    }

    @Test
    void persistenceFailureDoesNotRepeatToolExecution() {
        var failing = new CollaborationFlow(Duration.ofSeconds(2), answer -> {
            throw new IllegalStateException("database unavailable");
        }, metrics);
        var events = read(failing.run(() -> new Stub(Flux.just(ANSWER, DONE)), "q",
                () -> new Stub(Flux.just(ANSWER, DONE)), s -> s));
        assertEquals(List.of("answer", "handoff", "answer", "done"), types(events));
        assertEquals(1.0, metrics.get("agent.collaboration.persistence.failures")
                .tag("stage", "academic_researcher").counter().count());
    }

    @Test
    void idleTimeoutStopsResearch() {
        var research = new Stub(Flux.never());
        var shortFlow = new CollaborationFlow(Duration.ofMillis(50), saved::add, metrics);
        var events = read(shortFlow.run(() -> research, "q", () -> fail(), s -> s));
        assertEquals(List.of("error"), types(events));
        assertTrue(research.isCancelled());
        assertTrue(events.getFirst().get("content").asText().contains("超时"));
        assertEquals(1, metrics.get("agent.collaboration.stage.duration")
                .tags("stage", "academic_researcher", "outcome", "timeout").timer().count());
    }
}
