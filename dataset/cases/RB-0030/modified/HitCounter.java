package com.acme.metrics;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class HitCounter {
    private final Map<String, Long> hits = new ConcurrentHashMap<>();

    public void record(String path) {
        hits.merge(path, 1L, Long::sum);
    }

    public long count(String path) {
        return hits.getOrDefault(path, 0L);
    }
}
