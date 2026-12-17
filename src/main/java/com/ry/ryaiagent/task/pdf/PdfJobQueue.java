package com.ry.ryaiagent.task.pdf;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@ConditionalOnProperty(name = "app.pdf-jobs.enabled", havingValue = "true")
public class PdfJobQueue {
    static final String QUEUE = "academic.pdf.v1";
    private final PdfJobRepository jobs;
    private final RabbitTemplate rabbit;
    private final OpenTelemetry telemetry;

    public PdfJobQueue(PdfJobRepository jobs, RabbitTemplate rabbit, ObjectProvider<OpenTelemetry> tracing) {
        this.jobs = jobs;
        this.rabbit = rabbit;
        this.telemetry = tracing.getIfAvailable(OpenTelemetry::noop);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "app.pdf-jobs.enabled", havingValue = "true")
    static class Topology {
        @Bean
        Queue academicPdfQueue() {
            return QueueBuilder.durable(QUEUE).build();
        }
    }

    @Scheduled(fixedDelayString = "${app.pdf-jobs.dispatch-delay-ms:2000}")
    void dispatch() {
        for (var dispatch : jobs.reserveDispatch()) {
            UUID id = dispatch.id();
            try {
                if (publish(id, dispatch.traceParent())) jobs.postponeConfirmedDispatch(id);
                else log.warn("PDF job {} publish was not confirmed and routed", id);
            } catch (InterruptedException stop) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception error) {
                log.warn("PDF job {} publish will be retried: {}", id, error.getClass().getSimpleName());
            }
        }
    }

    boolean publish(UUID id, String upstream) throws Exception {
        var span = PdfJobTracing.start(telemetry, "pdf-job publish", SpanKind.PRODUCER, upstream);
        try {
            var correlation = new CorrelationData();
            var message = MessageBuilder.withBody(id.toString().getBytes(StandardCharsets.UTF_8))
                    .setContentType("text/plain").setContentEncoding("UTF-8")
                    .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                    .setMessageId(id.toString());
            String parent = PdfJobTracing.parentHeader(Context.root().with(span));
            if (parent != null) message.setHeader(PdfJobTracing.TRACE_PARENT, parent);
            rabbit.send("", QUEUE, message.build(), correlation);
            var confirm = correlation.getFuture().get(2, TimeUnit.SECONDS);
            boolean routed = confirm.isAck() && correlation.getReturned() == null;
            if (!routed) span.setStatus(StatusCode.ERROR, "publish not confirmed and routed");
            return routed;
        } catch (Exception error) {
            span.setStatus(StatusCode.ERROR);
            throw error;
        } finally {
            span.end();
        }
    }

    @RabbitListener(queues = QUEUE)
    void consume(Message message) {
        Object header = message.getMessageProperties().getHeader(PdfJobTracing.TRACE_PARENT);
        var span = PdfJobTracing.start(telemetry, "pdf-job process", SpanKind.CONSUMER,
                header instanceof String parent ? parent : null);
        try (var scope = span.makeCurrent()) {
            UUID id = UUID.fromString(new String(message.getBody(), StandardCharsets.UTF_8));
            span.setAttribute("pdf.job.outcome", process(id));
        } catch (RuntimeException error) {
            span.setStatus(StatusCode.ERROR);
            throw error;
        } finally {
            span.end();
        }
    }

    private String process(UUID id) {
        var optional = jobs.claim(id);
        if (optional.isEmpty()) return "duplicate";
        var claim = optional.orElseThrow();
        ExtractedPdf report;
        try {
            report = ExtractedPdf.read(claim.payload());
        } catch (ExtractedPdf.RejectedPdf invalid) {
            return jobs.complete(id, claim.attempt(), null, invalid.getMessage()) ? "rejected" : "lease-lost";
        }
        return jobs.complete(id, claim.attempt(), report, null) ? "success" : "lease-lost";
    }

    @Scheduled(cron = "0 15 3 * * *")
    void cleanup() {
        jobs.purgeExpiredResults();
    }
}
