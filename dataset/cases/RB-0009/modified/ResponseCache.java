package com.acme.gateway;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

public class ResponseCache {
    private final Map<String, byte[]> cache = new ConcurrentHashMap<>();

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
