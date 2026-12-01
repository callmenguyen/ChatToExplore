package com.chattoexplore.chat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reciprocal Rank Fusion (ADR 0006): score(id) = Σ 1 / (k + rank), rank starting at 1. */
public final class Rrf {

    private Rrf() {}

    public static List<Long> merge(List<List<Long>> rankings, int k, int topK) {
        Map<Long, Double> scores = new LinkedHashMap<>();
        for (List<Long> ranking : rankings) {
            for (int i = 0; i < ranking.size(); i++) {
                scores.merge(ranking.get(i), 1.0 / (k + i + 1), Double::sum);
            }
        }
        List<Map.Entry<Long, Double>> entries = new ArrayList<>(scores.entrySet());
        entries.sort((a, b) -> Double.compare(b.getValue(), a.getValue())); // stable: ties keep first-seen order
        return entries.stream().limit(topK).map(Map.Entry::getKey).toList();
    }
}
