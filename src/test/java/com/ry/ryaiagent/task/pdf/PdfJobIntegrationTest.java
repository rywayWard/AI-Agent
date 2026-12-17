package com.ry.ryaiagent.task.pdf;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.core.io.ClassPathResource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import io.opentelemetry.api.OpenTelemetry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RUN_PDF_JOB_INTEGRATION", matches = "true")
class PdfJobIntegrationTest {
    @Test
    void followsConfirmedDeliveryThroughToDatabaseAndRecoversExpiredClaims() throws Exception {
        var db = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:5432/pdf_jobs", "pdf_jobs", "pdf_jobs");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V7__academic_pdf_jobs.sql"),
                new ClassPathResource("db/migration/V8__pdf_job_trace_parent.sql")).execute(db);
        var jdbc = new JdbcTemplate(db);
        var jobs = new PdfJobRepository(jdbc);
        var accepted = jobs.submit("alice", UUID.randomUUID(), "same", PdfJobTest.examplePdf("Verified delivery"), null);
        var rabbit = new CachingConnectionFactory("127.0.0.1", 5672);
        rabbit.setUsername("pdf_jobs");
        rabbit.setPassword("pdf_jobs");
        rabbit.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        rabbit.setPublisherReturns(true);
        var listener = new SimpleMessageListenerContainer(rabbit);
        try {
            var template = new RabbitTemplate(rabbit);
            template.setMandatory(true);
            var queue = new PdfJobQueue(jobs, template,
                    new DefaultListableBeanFactory().getBeanProvider(OpenTelemetry.class));
            assertFalse(queue.publish(accepted.id(), null), "unroutable publish must not count as delivery");

            new RabbitAdmin(rabbit).declareQueue(new PdfJobQueue.Topology().academicPdfQueue());
            listener.setQueueNames(PdfJobQueue.QUEUE);
            listener.setMessageListener((org.springframework.amqp.core.MessageListener) queue::consume);
            listener.start();
            queue.dispatch();
            await(() -> "SUCCEEDED".equals(jobs.find(accepted.id(), "alice").orElseThrow().status()));
            assertTrue(queue.publish(accepted.id(), null), "duplicate message is safe to deliver");
            assertTrue(jobs.claim(accepted.id()).isEmpty());
            var result = jobs.find(accepted.id(), "alice").orElseThrow();
            assertEquals("Verified delivery", result.text());
            assertEquals(1, result.attempts());
            assertTrue(jobs.find(accepted.id(), "other-user").isEmpty());

            UUID request = UUID.randomUUID();
            var crash = jobs.submit("alice", request, "digest", PdfJobTest.examplePdf("Recover me"), null);
            assertEquals(crash, jobs.submit("alice", request, "other-digest", new byte[]{1}, null));
            var stale = jobs.claim(crash.id()).orElseThrow();
            assertTrue(jobs.claim(crash.id()).isEmpty());
            jdbc.update("""
                    UPDATE academic_pdf_job SET lease_until = CURRENT_TIMESTAMP - interval '1 second',
                    dispatch_after = CURRENT_TIMESTAMP - interval '1 second' WHERE id = ?
                    """, crash.id());
            var fresh = jobs.claim(crash.id()).orElseThrow();
            assertEquals(stale.attempt() + 1, fresh.attempt());
            assertFalse(jobs.complete(crash.id(), stale.attempt(), new ExtractedPdf(1, "stale"), null));
            assertTrue(jobs.complete(crash.id(), fresh.attempt(), new ExtractedPdf(1, "fresh"), null));
        } finally {
            listener.destroy();
            rabbit.destroy();
        }
    }

    private static void await(BooleanSupplier ready) throws InterruptedException {
        long stop = System.nanoTime() + java.time.Duration.ofSeconds(10).toNanos();
        while (!ready.getAsBoolean() && System.nanoTime() < stop) Thread.sleep(50);
        assertTrue(ready.getAsBoolean(), "worker did not persist a successful result");
    }
}
