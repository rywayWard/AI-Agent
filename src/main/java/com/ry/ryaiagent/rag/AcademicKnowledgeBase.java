package com.ry.ryaiagent.rag;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 学术知识库管理
 * 封装 PGVector academic_vectors 表的检索、入库、去重逻辑
 * 支持幂等 Embedding（基于 paperId + chunkIndex 去重）
 */
@Component
@Lazy
@Slf4j
public class AcademicKnowledgeBase {

    private static final String LEXICAL_EXPRESSION = """
            to_tsvector('simple', coalesce(metadata->>'title', '') || ' ' ||
                coalesce(metadata->>'sourceName', '') || ' ' || content)
            """;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final VectorStore academicVectorStore;
    private final EmbeddingModel embeddingModel;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectProvider<AcademicReranker> reranker;

    private record Candidate(Document document, Double fusionScore) {}

    @Value("${app.academic-researcher.hybrid-search-enabled:true}")
    private boolean hybridSearchEnabled;

    @Value("${app.academic-researcher.vector-store.schema-name:public}.${app.academic-researcher.vector-store.table-name:academic_vectors}")
    private String vectorTable;

    public AcademicKnowledgeBase(
            @Qualifier("academicVectorStore") VectorStore academicVectorStore,
            EmbeddingModel embeddingModel,
            JdbcTemplate jdbcTemplate,
            ObjectProvider<AcademicReranker> reranker) {
        this.academicVectorStore = academicVectorStore;
        this.embeddingModel = embeddingModel;
        this.jdbcTemplate = jdbcTemplate;
        this.reranker = reranker;
    }

    /**
     * 检索学术知识库
     *
     * @param query               查询文本
     * @param topK                返回最相关的 K 个结果
     * @param similarityThreshold 相似度阈值（0.0-1.0）
     * @return 检索到的文档片段列表
     */
    public List<Map<String, Object>> search(String query, int topK, double similarityThreshold) {
        return search(query, topK, similarityThreshold, null);
    }

    /**
     * 检索学术知识库（支持 sessionId 过滤）
     * 当 sessionId 非空时，仅返回该会话上传的文档；为空时返回全部（兼容旧逻辑）
     *
     * @param query               查询文本
     * @param topK                返回最相关的 K 个结果
     * @param similarityThreshold 相似度阈值（0.0-1.0）
     * @param sessionId           会话 ID（可选，非空时做会话隔离过滤）
     * @return 检索到的文档片段列表
     */
    public List<Map<String, Object>> search(String query, int topK, double similarityThreshold, String sessionId) {
        if (query == null || query.isBlank() || topK <= 0) {
            return List.of();
        }
        String scope = sessionId == null || sessionId.isBlank() ? null : sessionId.trim();
        boolean hybrid = hybridSearchEnabled && "public.academic_vectors".equals(vectorTable);
        AcademicReranker model = scope == null && topK <= AcademicReranker.CANDIDATE_LIMIT
                ? reranker.getIfAvailable() : null;
        int candidateLimit = hybrid || model != null ? Math.max(topK, Math.min(topK, 20) * 3) : topK;
        List<Document> semantic = semanticSearch(query, candidateLimit, similarityThreshold, scope);
        List<Document> lexical = hybrid ? lexicalSearch(query, candidateLimit, scope) : List.of();
        var candidates = lexical.isEmpty()
                ? semantic.stream().map(doc -> new Candidate(doc, null)).toList()
                : ReciprocalRankFusion.rank(candidateLimit, List.of(semantic, lexical)).stream()
                    .map(hit -> new Candidate(hit.document(), hit.score())).toList();
        if (model != null) {
            var modelCandidates = candidates.stream().limit(AcademicReranker.CANDIDATE_LIMIT).toList();
            var order = model.rank(query, modelCandidates.stream().map(Candidate::document).toList());
            if (!order.isEmpty()) {
                return order.stream().limit(topK).map(rank -> {
                    Candidate candidate = modelCandidates.get(rank.index());
                    var ranked = result(candidate.document(), candidate.fusionScore());
                    ranked.put("rerankScore", rank.score());
                    return ranked;
                }).toList();
            }
        }
        return candidates.stream().limit(topK).map(doc -> result(doc.document(), doc.fusionScore())).toList();
    }

    private List<Document> semanticSearch(String query, int topK, double threshold, String scope) {
        try {
            SearchRequest.Builder requestBuilder = SearchRequest.builder()
                    .query(query)
                    .topK(topK)
                    .similarityThreshold(threshold);
            if (scope != null) {
                requestBuilder.filterExpression(
                        new FilterExpressionBuilder().eq("sessionId", scope).build()
                );
            }
            return academicVectorStore.similaritySearch(requestBuilder.build());
        } catch (RuntimeException e) {
            log.warn("Academic vector retrieval failed: {}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    private List<Document> lexicalSearch(String query, int limit, String scope) {
        // Scope values remain bound parameters. Only the fixed predicate varies.
        String predicate = scope == null ? "metadata->>'sessionId' IS NULL" : "metadata->>'sessionId' = ?";
        String sql = """
                WITH q AS (SELECT websearch_to_tsquery('simple', ?) AS terms)
                SELECT id, content, metadata
                FROM public.academic_vectors CROSS JOIN q
                WHERE %s AND %s @@ q.terms
                ORDER BY ts_rank_cd(%s, q.terms) DESC, id
                LIMIT ?
                """.formatted(predicate, LEXICAL_EXPRESSION, LEXICAL_EXPRESSION);
        Object[] args = scope == null ? new Object[]{query, limit} : new Object[]{query, scope, limit};
        try {
            return jdbcTemplate.query(sql, (rs, row) -> {
                String raw = rs.getString("metadata");
                try {
                    Map<String, Object> metadata = raw == null ? Map.of()
                            : JSON.readValue(raw, new TypeReference<>() {});
                    return new Document(rs.getString("id"), rs.getString("content"),
                            metadata == null ? Map.of() : metadata);
                } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                    throw new java.sql.SQLException("Invalid document metadata", e);
                }
            }, args);
        } catch (org.springframework.dao.DataAccessException e) {
            log.warn("Academic lexical retrieval failed: {}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    private static Map<String, Object> result(Document document, Double fusionScore) {
        Map<String, Object> item = new HashMap<>();
        item.put("content", document.getText());
        item.put("metadata", document.getMetadata());
        item.put("score", document.getMetadata().getOrDefault("distance", 0.0));
        if (fusionScore != null) item.put("fusionScore", fusionScore);
        return item;
    }

    /**
     * 将论文内容入库（分块 + Embedding + 幂等写入）
     *
     * @param paperId       论文唯一标识（arXiv:XXXX.XXXXX 或 PMID:XXXXXXX）
     * @param title         论文标题
     * @param authors       作者
     * @param year          发表年份
     * @param source        来源（arxiv / pubmed / local）
     * @param evidenceLevel 证据等级（A/B/C/D）
     * @param sections      章节内容列表
     * @param filePath      原始文件路径
     */
    public void ingestPaper(String paperId, String title, String authors, int year,
                            String source, String evidenceLevel,
                            List<Map<String, String>> sections, String filePath) {
        log.info("Ingesting paper: id='{}', title='{}', sections={}", paperId, title, sections.size());

        try {
            List<Document> documents = new ArrayList<>();

            for (int i = 0; i < sections.size(); i++) {
                Map<String, String> section = sections.get(i);
                String sectionTitle = section.getOrDefault("heading", "Section " + (i + 1));
                String sectionContent = section.getOrDefault("content", "");

                if (sectionContent.isEmpty()) continue;

                // 构建元数据
                Map<String, Object> metadata = new HashMap<>();
                metadata.put("paperId", paperId);
                metadata.put("chunkIndex", i);
                metadata.put("title", title);
                metadata.put("authors", authors);
                metadata.put("year", year);
                metadata.put("source", source);
                metadata.put("evidenceLevel", evidenceLevel);
                metadata.put("section", sectionTitle);
                metadata.put("filePath", filePath);
                metadata.put("totalChunks", sections.size());

                // 创建文档
                Document doc = new Document(sectionContent, metadata);
                documents.add(doc);
            }

            // 幂等入库：先删除已存在的同 paperId 文档，再插入
            deleteByPaperId(paperId);

            // 批量添加
            academicVectorStore.add(documents);
            log.info("Paper ingested: id='{}', chunks={}", paperId, documents.size());

        } catch (Exception e) {
            log.error("Failed to ingest paper {}: {}", paperId, e.getMessage());
        }
    }

    /**
     * 将摘要内容入库（用于搜索结果，无需完整论文）
     *
     * @param paperId       论文唯一标识
     * @param title         论文标题
     * @param authors       作者
     * @param year          发表年份
     * @param source        来源
     * @param evidenceLevel 证据等级
     * @param abstractText  摘要内容
     */
    public void ingestAbstract(String paperId, String title, String authors, int year,
                               String source, String evidenceLevel, String abstractText) {
        log.info("Ingesting abstract: id='{}', title='{}'", paperId, title);

        try {
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("paperId", paperId);
            metadata.put("chunkIndex", 0);
            metadata.put("title", title);
            metadata.put("authors", authors);
            metadata.put("year", year);
            metadata.put("source", source);
            metadata.put("evidenceLevel", evidenceLevel);
            metadata.put("section", "Abstract");
            metadata.put("totalChunks", 1);

            Document doc = new Document(abstractText, metadata);

            // 幂等入库
            deleteByPaperId(paperId);

            academicVectorStore.add(List.of(doc));
            log.info("Abstract ingested: id='{}'", paperId);

        } catch (Exception e) {
            log.error("Failed to ingest abstract {}: {}", paperId, e.getMessage());
        }
    }

    /**
     * 按 paperId 删除已有文档（幂等入库前清理）
     */
    private void deleteByPaperId(String paperId) {
        try {
            // 使用 JdbcTemplate 直接删除 PGVector 中的记录
            int deleted = jdbcTemplate.update(
                    "DELETE FROM academic_vectors WHERE metadata->>'paperId' = ?",
                    paperId
            );
            if (deleted > 0) {
                log.info("Deleted {} existing chunks for paperId={}", deleted, paperId);
            }
        } catch (Exception e) {
            log.warn("Failed to delete existing chunks for paperId={}: {}", paperId, e.getMessage());
        }
    }

    /**
     * 按 sourceName + sessionId 删除已有文档（PDF 上传幂等入库前清理）
     */
    public void deleteBySourceAndSession(String sourceName, String sessionId) {
        try {
            int deleted = jdbcTemplate.update(
                    "DELETE FROM academic_vectors WHERE metadata->>'sourceName' = ? AND metadata->>'sessionId' = ?",
                    sourceName, sessionId
            );
            if (deleted > 0) {
                log.info("Deleted {} existing chunks for sourceName={}, sessionId={}", deleted, sourceName, sessionId);
            }
        } catch (Exception e) {
            log.warn("Failed to delete existing chunks for sourceName={}, sessionId={}: {}", sourceName, sessionId, e.getMessage());
        }
    }

    /**
     * 批量添加文档到向量库（供 Skill 调用）
     */
    public void addDocuments(List<Document> documents) {
        academicVectorStore.add(documents);
        log.info("Added {} documents to academic vector store", documents.size());
    }

    /**
     * 检查论文是否已入库
     */
    public boolean existsByPaperId(String paperId) {
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM academic_vectors WHERE metadata->>'paperId' = ?",
                    Integer.class, paperId
            );
            return count != null && count > 0;
        } catch (Exception e) {
            log.warn("Failed to check existence for paperId={}: {}", paperId, e.getMessage());
            return false;
        }
    }

    /**
     * 获取知识库统计信息
     */
    public Map<String, Object> getStats() {
        Map<String, Object> stats = new HashMap<>();
        try {
            Integer totalChunks = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM academic_vectors", Integer.class);
            stats.put("totalChunks", totalChunks);

            Integer uniquePapers = jdbcTemplate.queryForObject(
                    "SELECT COUNT(DISTINCT metadata->>'paperId') FROM academic_vectors", Integer.class);
            stats.put("uniquePapers", uniquePapers);

        } catch (Exception e) {
            log.warn("Failed to get stats: {}", e.getMessage());
            stats.put("error", e.getMessage());
        }
        return stats;
    }
}
