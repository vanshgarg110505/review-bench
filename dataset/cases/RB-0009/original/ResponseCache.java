package com.acme.gateway;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

public class ResponseCache {
    private static final int MAX_ENTRIES = 500;

    private final Map<String, byte[]> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
                    return size() > MAX_ENTRIES;
                }
            });

    public byte[] get(String url, Function<String, byte[]> loader) {
        byte[] hit = cache.get(url);
        if (hit != null) {
            return hit;
        }
        byte[] fresh = loader.apply(url);
        cache.put(url, fresh);
        return fresh;
    }
}
