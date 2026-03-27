package com.example.demo.config;

import com.example.demo.generator.SegmentedIdGeneratorFactory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import jakarta.annotation.PostConstruct;

/**
 * Registers Micrometer metrics for segment utilisation, prefetch latency,
 * MongoDB retry count, and segment exhaustion alerts.
 * Requirements 12.1–12.7
 */
@Configuration
@EnableScheduling
public class MetricsConfig {

    private static final Logger log = LoggerFactory.getLogger(MetricsConfig.class);

    private static final double EXHAUSTION_THRESHOLD = 0.90;

    private final SegmentedIdGeneratorFactory generatorFactory;
    private final MeterRegistry meterRegistry;

    private Counter exhaustionAlertCounter;

    public MetricsConfig(SegmentedIdGeneratorFactory generatorFactory, MeterRegistry meterRegistry) {
        this.generatorFactory = generatorFactory;
        this.meterRegistry = meterRegistry;
    }

    @PostConstruct
    public void registerMetrics() {
        // Segment utilisation gauges per PartyType (Requirement 12.1)
        Gauge.builder("segment.utilisation", generatorFactory,
                        f -> f.getGenerator("INDIVIDUAL").currentUtilisation())
                .tag("partyType", "INDIVIDUAL")
                .description("Current segment utilisation fraction for INDIVIDUAL")
                .register(meterRegistry);

        Gauge.builder("segment.utilisation", generatorFactory,
                        f -> f.getGenerator("ORGANISATION").currentUtilisation())
                .tag("partyType", "ORGANISATION")
                .description("Current segment utilisation fraction for ORGANISATION")
                .register(meterRegistry);

        // Prefetch latency timer (Requirement 12.3)
        Timer.builder("segment.prefetch.latency")
                .description("Time taken to fetch a new segment from MongoDB")
                .register(meterRegistry);

        // MongoDB retry counter (Requirement 12.4)
        Counter.builder("segment.fetch.retry")
                .description("Number of MongoDB retries during segment fetch")
                .register(meterRegistry);

        // Exhaustion alert counter (Requirement 12.7)
        exhaustionAlertCounter = Counter.builder("segment.exhaustion.alert")
                .description("Incremented when segment utilisation exceeds 90% and next segment is unavailable")
                .register(meterRegistry);
    }

    /**
     * Checks every 5 seconds whether any generator has high utilisation
     * without a prefetched next segment, and emits a warning + increments alert counter.
     * Requirement 12.7
     */
    @Scheduled(fixedDelay = 5000)
    public void checkSegmentExhaustion() {
        for (String partyType : new String[]{"INDIVIDUAL", "ORGANISATION"}) {
            var generator = generatorFactory.getGenerator(partyType);
            if (generator.currentUtilisation() > EXHAUSTION_THRESHOLD && !generator.isNextSegmentReady()) {
                log.warn("Segment utilisation for partyType={} exceeds 90% and next segment is not available", partyType);
                exhaustionAlertCounter.increment();
            }
        }
    }
}
