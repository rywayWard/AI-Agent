package com.ry.ryaiagent.tool.research;

import cn.hutool.json.JSONUtil;
import com.ry.ryaiagent.rag.AcademicKnowledgeBase;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地知识库检索工具
 * 封装 PGVector academic_vectors 表的检索逻辑
 * 通过 AcademicKnowledgeBase 进行向量相似度搜索
 */
@Slf4j
public class KnowledgeBaseSearchTool {

    private final AcademicKnowledgeBase knowledgeBase;
    private final double defaultSimilarityThreshold;
    private final int defaultTopK;

    public KnowledgeBaseSearchTool(AcademicKnowledgeBase knowledgeBase,
                                   double defaultSimilarityThreshold, int defaultTopK) {
        this.knowledgeBase = knowledgeBase;
        this.defaultSimilarityThreshold = defaultSimilarityThreshold;
        this.defaultTopK = defaultTopK;
    }

    @Tool(description = "Search the local academic knowledge base (PGVector) for relevant literature. "
            + "May combine vector similarity and keyword ranking. The similarity threshold applies only to vector candidates. "
            + "Returns document fragments with metadata (title, authors, year, evidence level). "
            + "The knowledge base is automatically populated with search results from searchPapers. "
            + "Search the knowledge base FIRST before using external search tools. "
            + "When sessionId is provided, only documents uploaded in that session are returned (session isolation).")
    public String searchKnowledgeBase(
            @ToolParam(description = "Search query, e.g. 'transformer self-attention mechanism'") String query,
            @ToolParam(description = "Session ID for session-isolated search. When provided, only documents from this session are returned.", required = false) String sessionId,
            @ToolParam(description = "Top-K results, default 5, max 20", required = false) Integer topK,
            @ToolParam(description = "Similarity threshold (0.0-1.0), default 0.7", required = false) Double similarityThreshold
    ) {
        int k = (topK != null && topK > 0 && topK <= 20) ? topK : defaultTopK;
        double threshold = (similarityThreshold != null && similarityThreshold > 0 && similarityThreshold <= 1.0)
                ? similarityThreshold : defaultSimilarityThreshold;

        log.info("Searching knowledge base: query='{}', topK={}, threshold={}, sessionId={}", query, k, threshold, sessionId);

        try {
            List<Map<String, Object>> results = knowledgeBase.search(query, k, threshold, sessionId);

            Map<String, Object> response = new HashMap<>();
            response.put("documents", results);
            response.put("totalFound", results.size());
            response.put("query", query);

            if (results.isEmpty()) {
                response.put("suggestion", "No relevant documents found in local knowledge base. Consider using searchPapers to search external databases.");
            }

            try {
                return JSONUtil.toJsonStr(response);
            } catch (Exception e) {
                return "{\"documents\":[],\"totalFound\":0,\"query\":\"" + query + "\"}";
            }

        } catch (Exception e) {
            log.error("Knowledge base search failed: {}", e.getMessage());
            Map<String, Object> errorResponse = new HashMap<>();
            errorResponse.put("documents", new java.util.ArrayList<>());
            errorResponse.put("totalFound", 0);
            errorResponse.put("error", "Search failed: " + e.getMessage());
            errorResponse.put("suggestion", "Knowledge base unavailable. Use searchPapers to search external databases.");
            try {
                return JSONUtil.toJsonStr(errorResponse);
            } catch (Exception ex) {
                return "{\"documents\":[],\"totalFound\":0,\"error\":\"" + e.getMessage() + "\"}";
            }
        }
    }
}
