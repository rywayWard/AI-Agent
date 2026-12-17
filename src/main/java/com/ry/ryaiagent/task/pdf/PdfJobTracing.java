package com.ry.ryaiagent.task.pdf;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapGetter;

import java.util.HashMap;
import java.util.List;

final class PdfJobTracing {
    static final String TRACE_PARENT = "traceparent";
    private static final W3CTraceContextPropagator PROPAGATOR = W3CTraceContextPropagator.getInstance();
    private static final TextMapGetter<String> GETTER = new TextMapGetter<>() {
        public Iterable<String> keys(String parent) {
            return List.of(TRACE_PARENT);
        }

        public String get(String parent, String key) {
            return TRACE_PARENT.equals(key) ? parent : null;
        }
    };

    private PdfJobTracing() {}

    static String parentHeader(Context context) {
        var carrier = new HashMap<String, String>();
        PROPAGATOR.inject(context, carrier, HashMap::put);
        return carrier.get(TRACE_PARENT);
    }

    static Span start(OpenTelemetry telemetry, String operation, SpanKind kind, String parent) {
        Context upstream = parent == null ? Context.root() : PROPAGATOR.extract(Context.root(), parent, GETTER);
        return telemetry.getTracer("com.ry.ryaiagent.pdf-jobs")
                .spanBuilder(operation).setParent(upstream).setSpanKind(kind).startSpan();
    }
}
