package com.ry.ryaiagent.rag;

import org.springframework.ai.document.Document;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

final class ReciprocalRankFusion {
    private static final int RANK_CONSTANT = 60;

    record Hit(Document document, double score) {}

    private ReciprocalRankFusion() {}

    static List<Hit> rank(int limit, List<List<Document>> signals) {
        Map<String, Hit> hits = new HashMap<>();
        for (List<Document> signal : signals) {
            var seen = new HashSet<String>();
            int rank = 0;
            for (Document document : signal) {
                if (!seen.add(document.getId())) continue;
                double score = 1.0 / (RANK_CONSTANT + ++rank);
                hits.merge(document.getId(), new Hit(document, score),
                        (previous, current) -> new Hit(previous.document(), previous.score() + current.score()));
            }
        }
        return hits.values().stream()
                .sorted(Comparator.comparingDouble(Hit::score).reversed()
                        .thenComparing(hit -> hit.document().getId()))
                .limit(limit)
                .toList();
    }
}
