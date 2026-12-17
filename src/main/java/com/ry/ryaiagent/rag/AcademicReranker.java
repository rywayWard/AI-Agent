package com.ry.ryaiagent.rag;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
@Slf4j
@ConditionalOnProperty(name = "app.academic-researcher.rerank.enabled", havingValue = "true")
class AcademicReranker {
    static final int CANDIDATE_LIMIT = 20;
    private static final Set<String> PUBLIC_SOURCES = Set.of("arxiv", "pubmed", "openalex");
    private static final String RERANK_PATH = "/api/v1/services/rerank/text-rerank/text-rerank";

    record Rank(int index, double score) {}

    private final RestClient client;
    private final URI endpoint;
    private final String apiKey;
    private final String model;

    @Autowired
    AcademicReranker(
            @Value("${app.academic-researcher.rerank.endpoint}") String endpoint,
            @Value("${spring.ai.dashscope.api-key:}") String apiKey,
            @Value("${app.academic-researcher.rerank.model:gte-rerank-v2}") String model) {
        this(providerEndpoint(endpoint), apiKey, model, createClient());
    }

    AcademicReranker(URI endpoint, String apiKey, String model, RestClient client) {
        if (apiKey.isBlank()) throw new IllegalArgumentException("DashScope rerank requires a configured API key");
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        this.model = model;
        this.client = client;
    }

    private static RestClient createClient() {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var requests = new JdkClientHttpRequestFactory(http);
        requests.setReadTimeout(Duration.ofSeconds(2));
        return RestClient.builder().requestFactory(requests).build();
    }

    List<Rank> rank(String query, List<Document> candidates) {
        if (candidates.size() < 2 || candidates.size() > CANDIDATE_LIMIT
                || candidates.stream().anyMatch(doc -> !isSharedPublicDocument(doc))) return List.of();
        List<String> texts = candidates.stream().map(doc -> truncate(doc.getText(), 1_500)).toList();
        try {
            var response = client.post().uri(endpoint)
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(apiKey))
                    .body(Map.of("model", model,
                            "input", Map.of("query", truncate(query, 500), "documents", texts),
                            "parameters", Map.of("top_n", texts.size(), "return_documents", false)))
                    .retrieve().body(JsonNode.class);
            return parse(response, texts.size());
        } catch (RuntimeException error) {
            log.warn("Academic model reranking skipped: {}", error.getClass().getSimpleName());
            return List.of();
        }
    }

    static boolean isSharedPublicDocument(Document doc) {
        Object source = doc.getMetadata().get("source");
        return !doc.getMetadata().containsKey("sessionId")
                && source instanceof String name && PUBLIC_SOURCES.contains(name.toLowerCase(Locale.ROOT))
                && doc.getText() != null && !doc.getText().isBlank();
    }

    static List<Rank> parse(JsonNode response, int count) {
        if (response == null) return List.of();
        JsonNode results = response.path("output").path("results");
        if (!results.isArray() || results.size() != count) return List.of();
        var ranks = new ArrayList<Rank>();
        var seen = new HashSet<Integer>();
        for (JsonNode row : results) {
            JsonNode index = row.path("index");
            JsonNode score = row.path("relevance_score");
            if (!index.isIntegralNumber() || !index.canConvertToInt() || !score.isNumber()
                    || !Double.isFinite(score.doubleValue())) return List.of();
            int position = index.intValue();
            if (position < 0 || position >= count || !seen.add(position)) return List.of();
            ranks.add(new Rank(position, score.doubleValue()));
        }
        ranks.sort(Comparator.comparingDouble(Rank::score).reversed().thenComparingInt(Rank::index));
        return List.copyOf(ranks);
    }

    static URI providerEndpoint(String address) {
        URI uri = URI.create(address);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        boolean providerHost = host.equals("dashscope.aliyuncs.com") || host.endsWith(".maas.aliyuncs.com");
        if (!"https".equals(uri.getScheme()) || !providerHost || uri.getUserInfo() != null
                || uri.getPort() != -1 || uri.getQuery() != null || uri.getFragment() != null
                || !RERANK_PATH.equals(uri.getPath())) {
            throw new IllegalArgumentException("Invalid DashScope rerank endpoint");
        }
        return uri;
    }

    private static String truncate(String text, int budget) {
        if (text.codePointCount(0, text.length()) <= budget) return text;
        return text.substring(0, text.offsetByCodePoints(0, budget));
    }
}
