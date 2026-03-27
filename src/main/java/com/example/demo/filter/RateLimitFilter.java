package com.example.demo.filter;

import com.example.demo.config.RateLimitConfig;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Servlet filter that enforces per-source-system rate limiting on POST /api/v1/parties.
 * Uses Bucket4j token-bucket algorithm keyed by the {@code sourceSystem} field in the request body.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final String PARTIES_PATH = "/api/v1/parties";
    // Matches "sourceSystem" : "VALUE" — handles optional whitespace and both quote styles
    private static final Pattern SOURCE_SYSTEM_PATTERN =
            Pattern.compile("\"sourceSystem\"\\s*:\\s*\"([^\"]+)\"");

    private final RateLimitConfig rateLimitConfig;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimitFilter(RateLimitConfig rateLimitConfig) {
        this.rateLimitConfig = rateLimitConfig;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        if (!PARTIES_PATH.equals(request.getRequestURI())) {
            filterChain.doFilter(request, response);
            return;
        }

        // Wrap so the body can be read multiple times
        ContentCachingRequestWrapper wrappedRequest = new ContentCachingRequestWrapper(request, 8192);

        String sourceSystem = extractSourceSystem(wrappedRequest);

        if (sourceSystem == null || sourceSystem.isBlank()) {
            filterChain.doFilter(wrappedRequest, response);
            return;
        }

        Bucket bucket = buckets.computeIfAbsent(sourceSystem, this::newBucket);

        if (bucket.tryConsume(1)) {
            filterChain.doFilter(wrappedRequest, response);
        } else {
            writeTooManyRequests(response, sourceSystem);
        }
    }

    private Bucket newBucket(String sourceSystem) {
        int rps = rateLimitConfig.getRequestsPerSecond();
        Bandwidth limit = Bandwidth.classic(rps, Refill.intervally(rps, Duration.ofSeconds(1)));
        return Bucket.builder().addLimit(limit).build();
    }

    private String extractSourceSystem(ContentCachingRequestWrapper request) {
        try {
            byte[] body = request.getInputStream().readAllBytes();
            if (body.length == 0) {
                return null;
            }
            String json = new String(body, StandardCharsets.UTF_8);
            Matcher matcher = SOURCE_SYSTEM_PATTERN.matcher(json);
            return matcher.find() ? matcher.group(1) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void writeTooManyRequests(HttpServletResponse response, String sourceSystem) throws IOException {
        response.setStatus(429);
        response.setContentType("application/json");
        response.setHeader("Retry-After", "1");
        String body = String.format(
                "{\"status\":429,\"title\":\"Too Many Requests\",\"detail\":\"Rate limit exceeded for sourceSystem: %s\"}",
                sourceSystem);
        response.getWriter().write(body);
    }
}
