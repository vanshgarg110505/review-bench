package com.reviewbench.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rejects oversized request bodies and applies a per-client fixed-window rate limit.
 * Writes get {@code writesPerMinute}; reads get ten times that. The client key is the remote address
 * (X-Forwarded-For is deliberately ignored so it cannot be spoofed to dodge the limit).
 */
public class RequestGuardFilter extends OncePerRequestFilter {

    static final long MAX_BODY_BYTES = 64 * 1024;

    private record Window(long startMinute, int count) {}

    private final int writesPerMinute;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public RequestGuardFilter(int writesPerMinute) {
        this.writesPerMinute = Math.max(1, writesPerMinute);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
            reject(response, 413, "Request body too large");
            return;
        }
        boolean write = !request.getMethod().equals("GET") && !request.getMethod().equals("HEAD");
        int limit = write ? writesPerMinute : writesPerMinute * 10;
        String key = request.getRemoteAddr() + (write ? "|w" : "|r");
        long minute = System.currentTimeMillis() / 60_000;
        Window w = windows.merge(key, new Window(minute, 1),
                (old, fresh) -> old.startMinute() == minute ? new Window(minute, old.count() + 1) : fresh);
        if (w.count() > limit) {
            response.setHeader("Retry-After", "60");
            reject(response, 429, "Rate limit exceeded");
            return;
        }
        if (windows.size() > 10_000) {
            windows.entrySet().removeIf(e -> e.getValue().startMinute() < minute);
        }
        chain.doFilter(request, response);
    }

    public static void reject(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getOutputStream().write(("{\"status\":" + status + ",\"message\":\"" + message + "\"}")
                .getBytes(StandardCharsets.UTF_8));
    }
}
