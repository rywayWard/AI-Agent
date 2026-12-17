package com.ry.ryaiagent.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AcademicRerankerTest {
    private static final String ENDPOINT =
            "https://dashscope.aliyuncs.com/api/v1/services/rerank/text-rerank/text-rerank";
    private static final List<Document> PUBLIC = List.of(
            new Document("doc A", Map.of("source", "arxiv")),
            new Document("doc B", Map.of("source", "pubmed")));
    private final RestClient.Builder client = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(client).build();
    private final AcademicReranker ranker = new AcademicReranker(AcademicReranker.providerEndpoint(ENDPOINT),
            "test-key", "gte-rerank-v2", client.build());

    @Test
    void mapsProviderIndicesBackToCandidateOrder() {
        server.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.parameters.top_n").value(2))
                .andExpect(jsonPath("$.input.documents[0]").value("doc A"))
                .andRespond(withSuccess("""
                        {"output":{"results":[
                          {"index":0,"relevance_score":0.1},{"index":1,"relevance_score":0.9}
                        ]}}
                        """, MediaType.APPLICATION_JSON));
        assertEquals(List.of(1, 0), ranker.rank("query", PUBLIC).stream().map(AcademicReranker.Rank::index).toList());
        server.verify();
    }

    @Test
    void skipsPrivateCandidatesWithoutSendingARequest() {
        assertTrue(ranker.rank("query", List.of(PUBLIC.getFirst(),
                new Document("private", Map.of("source", "arxiv", "sessionId", "private-session")))).isEmpty());
        server.verify();
    }

    @Test
    void serverFailureFallsBackAndMalformedRankingIsRejected() throws Exception {
        server.expect(requestTo(ENDPOINT)).andRespond(withServerError());
        assertTrue(ranker.rank("query", PUBLIC).isEmpty());
        server.verify();
        assertTrue(AcademicReranker.parse(new ObjectMapper().readTree("""
                {"output":{"results":[
                  {"index":1,"relevance_score":0.9},{"index":1,"relevance_score":0.5}
                ]}}
                """), 2).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> AcademicReranker.providerEndpoint("https://example.org"));
    }
}
