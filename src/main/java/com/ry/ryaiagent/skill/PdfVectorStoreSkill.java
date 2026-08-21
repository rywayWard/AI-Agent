package com.ry.ryaiagent.skill;

import com.ry.ryaiagent.rag.AcademicKnowledgeBase;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PDF 向量入库 Skill
 * 将 PDF 文本切片、Embedding 后写入 PGVector 向量库，完成 PDF-RAG 闭环。
 * 以 @Component 注册为 Spring Bean，通过 Spring AI @Tool 注解暴露给 Agent。
 * 运行在 SpringBoot 同一 JVM，不启动额外进程。
 *
 * 入参：
 * - documentText: PdfParseSkill 输出的清洗后 PDF 文本
 * - sourceName: 文档来源标识（上传文件名）
 * - sessionId: 会话 ID，元数据绑定会话，隔离不同会话知识库
 */
@Component
@Slf4j
public class PdfVectorStoreSkill {

    /** 单份文档最大总文本字符数，超长截断防止 Embedding 压力过大 */
    private static final int MAX_DOCUMENT_CHARS = 150000;

    private final AcademicKnowledgeBase academicKnowledgeBase;

    public PdfVectorStoreSkill(AcademicKnowledgeBase academicKnowledgeBase) {
        this.academicKnowledgeBase = academicKnowledgeBase;
    }

    @Tool(description = "Split PDF text into chunks, generate embeddings, and store into the PGVector knowledge base. "
            + "Use this after parsePdfText to make the PDF content searchable via searchKnowledgeBase. "
            + "Each chunk carries metadata with sourceName and sessionId for session isolation. "
            + "Different sessions cannot access each other's documents.")
    public String storePdfToVector(
            @ToolParam(description = "Cleaned PDF text content from parsePdfText output. Must be non-empty and at least 50 characters.")
            String documentText,
            @ToolParam(description = "Document source identifier (e.g. uploaded filename like 'attention-is-all-you-need.pdf')")
            String sourceName,
            @ToolParam(description = "Session ID for knowledge base isolation. Documents stored under this sessionId are only retrievable within the same session.")
            String sessionId,
            @ToolParam(description = "Server disk file path of the uploaded PDF (optional, for resource cleanup tracking). "
                    + "Example: 'D:/workspace/default/academic-researcher/uploads/1724248800000_test.pdf'", required = false)
            String filePath
    ) {
        log.info("PdfVectorStoreSkill: storing PDF to vector, sourceName={}, sessionId={}, textLength={}",
                sourceName, sessionId, documentText != null ? documentText.length() : 0);

        // 1. 基本校验
        if (documentText == null || documentText.isBlank()) {
            return "Error: Document text cannot be empty.";
        }
        String text = documentText.trim();
        if (text.length() < 50) {
            return "Error: Document text is too short (" + text.length() + " chars). Minimum 50 characters required for meaningful embedding.";
        }
        if (sourceName == null || sourceName.isBlank()) {
            return "Error: Source name cannot be empty.";
        }
        if (sessionId == null || sessionId.isBlank()) {
            return "Error: Session ID cannot be empty. Session ID is required for knowledge base isolation.";
        }

        // 2. 截断保护
        boolean truncated = false;
        if (text.length() > MAX_DOCUMENT_CHARS) {
            log.warn("PdfVectorStoreSkill: document text too long ({}), truncating to {} chars",
                    text.length(), MAX_DOCUMENT_CHARS);
            text = text.substring(0, MAX_DOCUMENT_CHARS);
            truncated = true;
        }

        try {
            // 3. 创建 Document 对象
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("sourceName", sourceName.trim());
            metadata.put("sessionId", sessionId.trim());
            metadata.put("type", "pdf-upload");
            if (filePath != null && !filePath.isBlank()) {
                metadata.put("filePath", filePath.trim());
            }

            Document document = new Document(text, metadata);

            // 4. 文本切片：TokenTextSplitter (chunk_size=800, overlap=120)
            TokenTextSplitter splitter = new TokenTextSplitter(800, 120, 10, 5000, true);
            List<Document> chunks = splitter.apply(List.of(document));

            if (chunks.isEmpty()) {
                return "Error: Text splitting produced no chunks. The document may be too short or contain only non-text content.";
            }

            // 5. 给每个 chunk 补充元数据
            for (int i = 0; i < chunks.size(); i++) {
                Document chunk = chunks.get(i);
                Map<String, Object> chunkMeta = new HashMap<>(chunk.getMetadata());
                chunkMeta.put("sourceName", sourceName.trim());
                chunkMeta.put("sessionId", sessionId.trim());
                chunkMeta.put("type", "pdf-upload");
                chunkMeta.put("chunkIndex", i);
                chunkMeta.put("totalChunks", chunks.size());
                if (filePath != null && !filePath.isBlank()) {
                    chunkMeta.put("filePath", filePath.trim());
                }
                // 用反射或重建设置 metadata（Document.metadata 是不可变的，需重建）
                chunks.set(i, new Document(chunk.getId(), chunk.getText(), chunkMeta));
            }

            // 6. 幂等入库：先删除同 sourceName + sessionId 的旧文档
            academicKnowledgeBase.deleteBySourceAndSession(sourceName.trim(), sessionId.trim());

            // 7. 写入 PGVector
            academicKnowledgeBase.addDocuments(chunks);

            // 8. 构建结果
            StringBuilder result = new StringBuilder();
            result.append("PDF document stored to vector database successfully.\n");
            result.append("Source: ").append(sourceName.trim()).append("\n");
            result.append("Session: ").append(sessionId.trim()).append("\n");
            result.append("Chunks: ").append(chunks.size()).append("\n");
            result.append("Total characters: ").append(text.length());
            if (truncated) {
                result.append(" (truncated from ").append(documentText.trim().length()).append(")");
            }
            result.append("\n");
            result.append("You can now use searchKnowledgeBase with sessionId='").append(sessionId.trim())
                    .append("' to retrieve content from this document.");

            return result.toString();

        } catch (Exception e) {
            log.error("PdfVectorStoreSkill: failed to store PDF to vector: {}", e.getMessage());
            return "Error: Failed to store document to vector database: " + e.getMessage();
        }
    }
}
