package com.ry.ryaiagent.task.pdf;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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

    public PdfJobQueue(PdfJobRepository jobs, RabbitTemplate rabbit) {
        this.jobs = jobs;
        this.rabbit = rabbit;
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
        for (UUID id : jobs.reserveDispatch()) {
            try {
                if (publish(id)) jobs.postponeConfirmedDispatch(id);
                else log.warn("PDF job {} publish was not confirmed and routed", id);
            } catch (InterruptedException stop) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception error) {
                log.warn("PDF job {} publish will be retried: {}", id, error.getClass().getSimpleName());
            }
        }
    }

    boolean publish(UUID id) throws Exception {
        var correlation = new CorrelationData();
        var message = MessageBuilder.withBody(id.toString().getBytes(StandardCharsets.UTF_8))
                .setContentType("text/plain").setContentEncoding("UTF-8")
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(id.toString()).build();
        rabbit.send("", QUEUE, message, correlation);
        var confirm = correlation.getFuture().get(2, TimeUnit.SECONDS);
        return confirm.isAck() && correlation.getReturned() == null;
    }

    @RabbitListener(queues = QUEUE)
    void consume(String rawId) {
        UUID id = UUID.fromString(rawId);
        var optional = jobs.claim(id);
        if (optional.isEmpty()) return;
        var claim = optional.orElseThrow();
        ExtractedPdf report;
        try {
            report = ExtractedPdf.read(claim.payload());
        } catch (ExtractedPdf.RejectedPdf invalid) {
            jobs.complete(id, claim.attempt(), null, invalid.getMessage());
            return;
        }
        jobs.complete(id, claim.attempt(), report, null);
    }

    @Scheduled(cron = "0 15 3 * * *")
    void cleanup() {
        jobs.purgeExpiredResults();
    }
}
