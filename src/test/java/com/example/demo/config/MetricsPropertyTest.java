package com.example.demo.config;

import com.example.demo.generator.Segment;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Property-based tests for metrics registration.
 *
 * P9 – Validates: Requirements 12.1
 *   Segment utilisation gauge value always stays in [0.0, 1.0].
 */
class MetricsPropertyTest {

    /**
     * P9: Segment utilisation gauge value always stays in [0.0, 1.0].
     *
     * Tests that usedFraction() — the value sourced by the segment utilisation gauge —
     * is always within [0.0, 1.0] regardless of segment size and number of IDs consumed.
     *
     * Validates: Requirements 12.1
     */
    @Property(tries = 500)
    void p9_segmentUtilisationGaugeAlwaysInUnitInterval(
            @ForAll @IntRange(min = 10, max = 1000) int segmentSize,
            @ForAll @IntRange(min = 0, max = 1000) int idsConsumed) {

        // Clamp idsConsumed to segmentSize so we don't exceed the segment
        int toConsume = Math.min(idsConsumed, segmentSize);

        Segment segment = new Segment(0, segmentSize);

        for (int i = 0; i < toConsume; i++) {
            segment.nextValue();
        }

        double utilisation = segment.usedFraction();

        assertThat(utilisation)
                .as("usedFraction() must be >= 0.0 after consuming %d of %d IDs", toConsume, segmentSize)
                .isGreaterThanOrEqualTo(0.0);
        assertThat(utilisation)
                .as("usedFraction() must be <= 1.0 after consuming %d of %d IDs", toConsume, segmentSize)
                .isLessThanOrEqualTo(1.0);
    }

    /**
     * P9 (gauge registration variant): The Micrometer gauge backed by usedFraction()
     * always reports a value in [0.0, 1.0].
     *
     * Validates: Requirements 12.1
     */
    @Property(tries = 200)
    void p9_gaugeRegistrationReportsUtilisationInUnitInterval(
            @ForAll @IntRange(min = 10, max = 1000) int segmentSize,
            @ForAll @IntRange(min = 0, max = 1000) int idsConsumed) {

        int toConsume = Math.min(idsConsumed, segmentSize);

        Segment segment = new Segment(0, segmentSize);

        // Register a gauge backed by the segment's usedFraction(), mirroring MetricsConfig
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        Gauge.builder("segment.utilisation", segment, Segment::usedFraction)
                .tag("partyType", "TEST")
                .description("Current segment utilisation fraction")
                .register(registry);

        for (int i = 0; i < toConsume; i++) {
            segment.nextValue();
        }

        double gaugeValue = registry.get("segment.utilisation")
                .tag("partyType", "TEST")
                .gauge()
                .value();

        assertThat(gaugeValue)
                .as("gauge value must be >= 0.0 after consuming %d of %d IDs", toConsume, segmentSize)
                .isGreaterThanOrEqualTo(0.0);
        assertThat(gaugeValue)
                .as("gauge value must be <= 1.0 after consuming %d of %d IDs", toConsume, segmentSize)
                .isLessThanOrEqualTo(1.0);
    }
}
