package com.acme.metrics;

import java.util.HashMap;
import java.util.Map;

public class HitCounter {
    private final Map<String, Long> hits = new HashMap<>();

    public synchronized void record(String path) {
        hits.put(path, hits.getOrDefault(path, 0L) + 1);
    }

    public synchronized long count(String path) {
        return hits.getOrDefault(path, 0L);
    }
}
