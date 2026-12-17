package com.ry.ryaiagent.task.pdf;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PdfJobTracingTest {
    @Test
    void databaseAndBrokerHeadersPreserveParentageAcrossFreshContexts() {
        var exporter = InMemorySpanExporter.create();
        try (var provider = SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(exporter)).build()) {
            var telemetry = OpenTelemetrySdk.builder().setTracerProvider(provider).build();
            var submit = telemetry.getTracer("test").spanBuilder("submit").startSpan();
            String persisted = PdfJobTracing.parentHeader(Context.root().with(submit));
            submit.end();

            var publish = PdfJobTracing.start(telemetry, "publish", SpanKind.PRODUCER, persisted);
            String header = PdfJobTracing.parentHeader(Context.root().with(publish));
            publish.end();

            var consume = PdfJobTracing.start(telemetry, "consume", SpanKind.CONSUMER, header);
            consume.end();

            var spans = exporter.getFinishedSpanItems();
            assertEquals(3, spans.size());
            assertEquals(spans.get(0).getSpanId(), spans.get(1).getParentSpanId());
            assertEquals(spans.get(1).getSpanId(), spans.get(2).getParentSpanId());
            assertEquals(spans.get(0).getTraceId(), spans.get(2).getTraceId());
        }
    }

    @Test
    void missingOrMalformedParentIsSupportedForExistingRows() {
        assertNull(PdfJobTracing.parentHeader(Context.root()));
        var exporter = InMemorySpanExporter.create();
        try (var provider = SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(exporter)).build()) {
            var telemetry = OpenTelemetrySdk.builder().setTracerProvider(provider).build();
            PdfJobTracing.start(telemetry, "publish", SpanKind.PRODUCER, "invalid").end();
            assertFalse(exporter.getFinishedSpanItems().getFirst().getParentSpanContext().isValid());
        }
    }
}
