package com.ry.ryaiagent.task.pdf;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@ConditionalOnProperty(name = "app.pdf-jobs.enabled", havingValue = "true")
public class PdfJobRepository {
    private final JdbcTemplate jdbc;

    public record Status(UUID id, String status, int attempts, Integer pages, String text,
                         String failureCode, OffsetDateTime updatedAt) {}

    record Accepted(UUID id, String payloadHash) {}
    record Claim(int attempt, byte[] payload) {}
    record Dispatch(UUID id, String traceParent) {}

    public PdfJobRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Accepted submit(String owner, UUID requestId, String hash, byte[] payload, String traceParent) {
        jdbc.update("""
                INSERT INTO academic_pdf_job (owner_id, request_id, payload_hash, payload, trace_parent)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT (owner_id, request_id) DO NOTHING
                """, owner, requestId, hash, payload, traceParent);
        return jdbc.queryForObject("""
                SELECT id, payload_hash FROM academic_pdf_job WHERE owner_id = ? AND request_id = ?
                """, (rs, row) -> new Accepted(rs.getObject("id", UUID.class), rs.getString("payload_hash")),
                owner, requestId);
    }

    public Optional<Status> find(UUID id, String owner) {
        return jdbc.query("""
                SELECT id, status, attempts, page_count, result_text, failure_code, updated_at
                FROM academic_pdf_job WHERE id = ? AND owner_id = ?
                """, (rs, row) -> new Status(rs.getObject("id", UUID.class), rs.getString("status"),
                rs.getInt("attempts"), rs.getObject("page_count", Integer.class),
                rs.getString("result_text"), rs.getString("failure_code"),
                rs.getObject("updated_at", OffsetDateTime.class)), id, owner).stream().findFirst();
    }

    List<Dispatch> reserveDispatch() {
        jdbc.update("""
                UPDATE academic_pdf_job
                SET status = 'FAILED', failure_code = 'WORKER_RETRY_EXHAUSTED', payload = NULL,
                    lease_until = NULL, updated_at = CURRENT_TIMESTAMP
                WHERE status = 'RUNNING' AND lease_until <= CURRENT_TIMESTAMP AND attempts >= 3
                """);
        return jdbc.query("""
                WITH due AS (
                    SELECT id FROM academic_pdf_job
                    WHERE dispatch_after <= CURRENT_TIMESTAMP
                      AND (status = 'QUEUED' OR (status = 'RUNNING' AND lease_until <= CURRENT_TIMESTAMP))
                    ORDER BY dispatch_after, id LIMIT 5 FOR UPDATE SKIP LOCKED
                )
                UPDATE academic_pdf_job j SET dispatch_after = CURRENT_TIMESTAMP + interval '30 seconds'
                FROM due WHERE j.id = due.id RETURNING j.id, j.trace_parent
                """, (rs, row) -> new Dispatch(rs.getObject("id", UUID.class), rs.getString("trace_parent")));
    }

    void postponeConfirmedDispatch(UUID id) {
        jdbc.update("""
                UPDATE academic_pdf_job SET dispatch_after = CURRENT_TIMESTAMP + interval '5 minutes'
                WHERE id = ? AND (status = 'QUEUED' OR (status = 'RUNNING' AND lease_until <= CURRENT_TIMESTAMP))
                """, id);
    }

    Optional<Claim> claim(UUID id) {
        return jdbc.query("""
                UPDATE academic_pdf_job
                SET status = 'RUNNING', attempts = attempts + 1,
                    lease_until = CURRENT_TIMESTAMP + interval '5 minutes',
                    dispatch_after = CURRENT_TIMESTAMP + interval '5 minutes', updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND attempts < 3
                  AND (status = 'QUEUED' OR (status = 'RUNNING' AND lease_until <= CURRENT_TIMESTAMP))
                RETURNING attempts, payload
                """, (rs, row) -> new Claim(rs.getInt("attempts"), rs.getBytes("payload")), id).stream().findFirst();
    }

    boolean complete(UUID id, int attempt, ExtractedPdf pdf, String failureCode) {
        return jdbc.update("""
                UPDATE academic_pdf_job
                SET status = ?, result_text = ?, page_count = ?, failure_code = ?, payload = NULL,
                    lease_until = NULL, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'RUNNING' AND attempts = ?
                """, pdf == null ? "FAILED" : "SUCCEEDED", pdf == null ? null : pdf.text(),
                pdf == null ? null : pdf.pages(), failureCode, id, attempt) == 1;
    }

    void purgeExpiredResults() {
        jdbc.update("""
                DELETE FROM academic_pdf_job WHERE status IN ('SUCCEEDED', 'FAILED')
                AND updated_at < CURRENT_TIMESTAMP - interval '7 days'
                """);
    }
}
