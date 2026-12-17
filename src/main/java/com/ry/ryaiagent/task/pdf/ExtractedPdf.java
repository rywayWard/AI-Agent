package com.ry.ryaiagent.task.pdf;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.io.Writer;

record ExtractedPdf(int pages, String text) {
    static final int MAX_BYTES = 1024 * 1024;
    private static final int MAX_PAGES = 100;
    private static final int MAX_TEXT_LENGTH = 100_000;

    static ExtractedPdf read(byte[] payload) throws RejectedPdf {
        try (var document = Loader.loadPDF(payload)) {
            int pages = document.getNumberOfPages();
            if (pages > MAX_PAGES) throw new RejectedPdf("PAGE_LIMIT");
            var writer = new BoundedText();
            new PDFTextStripper().writeText(document, writer);
            String text = writer.text.toString().replace("\0", "").strip();
            if (text.isBlank()) throw new RejectedPdf("NO_TEXT");
            return new ExtractedPdf(pages, text);
        } catch (InvalidPasswordException e) {
            throw new RejectedPdf("PASSWORD_REQUIRED");
        } catch (TextLimit e) {
            throw new RejectedPdf("TEXT_LIMIT");
        } catch (IOException e) {
            throw new RejectedPdf("INVALID_PDF");
        }
    }

    static final class RejectedPdf extends Exception {
        RejectedPdf(String code) {
            super(code);
        }
    }

    private static final class TextLimit extends IOException {}

    private static final class BoundedText extends Writer {
        final StringBuilder text = new StringBuilder();

        @Override
        public void write(char[] chars, int offset, int length) throws IOException {
            if (length > MAX_TEXT_LENGTH - text.length()) throw new TextLimit();
            text.append(chars, offset, length);
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
    }
}
