package com.ry.ryaiagent.task.pdf;

import io.opentelemetry.context.Context;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/academic/pdf-jobs")
@ConditionalOnProperty(name = "app.pdf-jobs.enabled", havingValue = "true")
public class PdfJobController {
    private final PdfJobRepository jobs;

    public PdfJobController(PdfJobRepository jobs) {
        this.jobs = jobs;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<Map<String, UUID>> submit(@RequestParam("file") MultipartFile file,
                                             @RequestHeader(name = "Idempotency-Key", required = false) UUID key,
                                             Principal owner,
                                             jakarta.servlet.http.HttpServletRequest request) throws IOException {
        if (file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PDF is empty");
        if (file.getSize() > ExtractedPdf.MAX_BYTES) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        byte[] payload = file.getBytes();
        if (payload.length < 5 || payload[0] != '%' || payload[1] != 'P'
                || payload[2] != 'D' || payload[3] != 'F' || payload[4] != '-') {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected a PDF file");
        }
        UUID requestId = key == null ? UUID.randomUUID() : key;
        String hash = sha256(payload);
        var accepted = jobs.submit(owner.getName(), requestId, hash, payload,
                PdfJobTracing.parentHeader(Context.current()));
        if (!hash.equals(accepted.payloadHash())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency-Key already used for a different PDF");
        }
        URI location = URI.create(request.getContextPath() + "/academic/pdf-jobs/" + accepted.id());
        return ResponseEntity.accepted().location(location).body(Map.of("id", accepted.id(), "requestId", requestId));
    }

    @GetMapping("/{id}")
    ResponseEntity<PdfJobRepository.Status> status(@PathVariable UUID id, Principal owner) {
        return jobs.find(id, owner.getName())
                .map(result -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
