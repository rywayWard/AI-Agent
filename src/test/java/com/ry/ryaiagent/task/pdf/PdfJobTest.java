package com.ry.ryaiagent.task.pdf;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PdfJobTest {
    @Test
    void extractsTextAndPageCount() throws Exception {
        var result = ExtractedPdf.read(examplePdf("Paper notes"));
        assertEquals(1, result.pages());
        assertEquals("Paper notes", result.text());
    }

    @Test
    void rejectsBrokenPdfWithoutLeakingParserDetails() {
        var invalid = assertThrows(ExtractedPdf.RejectedPdf.class,
                () -> ExtractedPdf.read("%PDF-1.4 malformed".getBytes(StandardCharsets.UTF_8)));
        assertEquals("INVALID_PDF", invalid.getMessage());
    }

    @Test
    void rejectsFilesBeforeEnqueueAndBuildsPollLocation() throws Exception {
        var id = UUID.randomUUID();
        var key = UUID.randomUUID();
        var controller = new PdfJobController(new PdfJobRepository(null) {
            @Override
            Accepted submit(String owner, UUID requestId, String hash, byte[] payload, String traceParent) {
                assertEquals("reader", owner);
                assertEquals(key, requestId);
                return new Accepted(id, hash);
            }
        });
        var request = new MockHttpServletRequest();
        request.setContextPath("/api");
        var wrong = new MockMultipartFile("file", new byte[]{1});
        var rejection = assertThrows(ResponseStatusException.class,
                () -> controller.submit(wrong, null, () -> "reader", request));
        assertEquals(400, rejection.getStatusCode().value());
        var accepted = controller.submit(new MockMultipartFile("file", examplePdf("Test")),
                key, () -> "reader", request);
        assertEquals(202, accepted.getStatusCode().value());
        assertEquals("/api/academic/pdf-jobs/" + id, accepted.getHeaders().getLocation().toString());
    }

    @Test
    void rejectsReusingAKeyWithDifferentContent() throws Exception {
        var controller = new PdfJobController(new PdfJobRepository(null) {
            @Override
            Accepted submit(String owner, UUID requestId, String hash, byte[] payload, String traceParent) {
                return new Accepted(UUID.randomUUID(), "previous-content-hash");
            }
        });
        var different = new MockMultipartFile("file", examplePdf("Changed document"));
        var conflict = assertThrows(ResponseStatusException.class,
                () -> controller.submit(different, UUID.randomUUID(), () -> "reader", new MockHttpServletRequest()));
        assertEquals(409, conflict.getStatusCode().value());
    }

    static byte[] examplePdf(String text) throws Exception {
        try (var pdf = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            var page = new PDPage();
            pdf.addPage(page);
            try (var stream = new PDPageContentStream(pdf, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(40, 750);
                stream.showText(text);
                stream.endText();
            }
            pdf.save(bytes);
            return bytes.toByteArray();
        }
    }
}
