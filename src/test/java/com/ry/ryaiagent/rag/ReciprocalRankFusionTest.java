package com.ry.ryaiagent.rag;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReciprocalRankFusionTest {
    private final Document semantic = new Document("semantic", "Paraphrase", Map.of());
    private final Document shared = new Document("shared", "Matches both channels", Map.of());
    private final Document lexical = new Document("lexical", "Exact title match", Map.of());

    @Test
    void favorsAgreementAndKeepsExactMatches() {
        var results = ReciprocalRankFusion.rank(3, List.of(List.of(semantic, shared), List.of(lexical, shared)));
        assertEquals(List.of(shared, lexical, semantic), results.stream().map(ReciprocalRankFusion.Hit::document).toList());
    }

    @Test
    void duplicateFromSameChannelDoesNotAccumulateScore() {
        var results = ReciprocalRankFusion.rank(2, List.of(List.of(semantic, semantic), List.of(lexical)));
        assertEquals(results.getFirst().score(), results.getLast().score());
        assertEquals(lexical, results.getFirst().document());
    }

    @Test
    void oneAvailableChannelRetainsItsRankingAndRespectsLimit() {
        var results = ReciprocalRankFusion.rank(1, List.of(List.of(), List.of(semantic, shared)));
        assertEquals(List.of(semantic), results.stream().map(ReciprocalRankFusion.Hit::document).toList());
    }
}
