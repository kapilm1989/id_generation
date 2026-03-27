package com.example.demo.filter;

import com.example.demo.config.RateLimitConfig;
import jakarta.servlet.FilterChain;
import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Property-based tests for {@link RateLimitFilter}.
 *
 * P8 – Validates: Requirements 11.1, 11.2, 11.3
 *   For any sourceSystem, exactly rateLimit requests succeed per time window
 *   and all subsequent requests within the same window receive 429.
 */
class RateLimitPropertyTest {

    /**
     * P8: For any sourceSystem, exactly rateLimit requests succeed per time window
     * and all subsequent requests within the same window receive 429.
     *
     * **Validates: Requirements 11.1, 11.2, 11.3**
     */
    @Property
    void p8_rateLimitEnforcedPerSourceSystem(
            @ForAll @IntRange(min = 1, max = 20) int rateLimit,
            @ForAll @IntRange(min = 1, max = 10) int extraRequests,
            @ForAll("sourceSystems") String sourceSystem
    ) throws Exception {
        // Arrange: build filter with the given rateLimit
        RateLimitConfig config = new RateLimitConfig();
        config.setRequestsPerSecond(rateLimit);

        RateLimitFilter filter = new RateLimitFilter(config);

        int totalRequests = rateLimit + extraRequests;
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger tooManyCount = new AtomicInteger(0);

        // Act: fire totalRequests through the filter
        for (int i = 0; i < totalRequests; i++) {
            MockHttpServletRequest request = buildRequest(sourceSystem);
            MockHttpServletResponse response = new MockHttpServletResponse();

            // FilterChain that records a successful pass-through
            FilterChain chain = (req, res) -> successCount.incrementAndGet();

            filter.doFilterInternal(request, response, chain);

            if (response.getStatus() == 429) {
                tooManyCount.incrementAndGet();
                assertThat(response.getHeader("Retry-After"))
                        .as("429 response must include Retry-After header")
                        .isNotNull();
            }
        }

        // Assert: exactly rateLimit requests succeeded
        assertThat(successCount.get())
                .as("Exactly rateLimit=%d requests should succeed", rateLimit)
                .isEqualTo(rateLimit);

        // Assert: all extra requests were rejected with 429
        assertThat(tooManyCount.get())
                .as("All %d extra requests should receive 429", extraRequests)
                .isEqualTo(extraRequests);
    }

    /**
     * P8 (isolation): Rate limits are applied independently per sourceSystem —
     * requests from one sourceSystem do not consume tokens from another.
     *
     * **Validates: Requirements 11.3**
     */
    @Property
    void p8_rateLimitIsIsolatedPerSourceSystem(
            @ForAll @IntRange(min = 1, max = 10) int rateLimit
    ) throws Exception {
        RateLimitConfig config = new RateLimitConfig();
        config.setRequestsPerSecond(rateLimit);
        RateLimitFilter filter = new RateLimitFilter(config);

        String systemA = "SYSTEM_A";
        String systemB = "SYSTEM_B";

        AtomicInteger successA = new AtomicInteger(0);
        AtomicInteger successB = new AtomicInteger(0);

        // Exhaust system A's bucket
        for (int i = 0; i < rateLimit; i++) {
            MockHttpServletRequest req = buildRequest(systemA);
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilterInternal(req, res, (rq, rs) -> successA.incrementAndGet());
        }

        // System B should still have its full quota
        for (int i = 0; i < rateLimit; i++) {
            MockHttpServletRequest req = buildRequest(systemB);
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilterInternal(req, res, (rq, rs) -> successB.incrementAndGet());
        }

        assertThat(successA.get()).isEqualTo(rateLimit);
        assertThat(successB.get())
                .as("System B should have its own independent quota of %d", rateLimit)
                .isEqualTo(rateLimit);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private MockHttpServletRequest buildRequest(String sourceSystem) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/parties");
        request.setContentType("application/json");
        String body = String.format(
                "{\"sourceSystem\":\"%s\",\"sourceSystemIdentifierId\":\"ID-001\",\"partyType\":\"INDIVIDUAL\"}",
                sourceSystem);
        request.setContent(body.getBytes());
        return request;
    }

    @Provide
    Arbitrary<String> sourceSystems() {
        return Arbitraries.of("CORE_BANKING", "CRM_SYSTEM", "LOAN_ORIGINATION", "KYC_SERVICE", "PAYMENTS_HUB");
    }
}
