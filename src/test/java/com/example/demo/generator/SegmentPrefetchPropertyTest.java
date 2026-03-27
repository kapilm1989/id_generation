package com.example.demo.generator;

import com.example.demo.model.PartyIdCounter;
import net.jqwik.api.*;
import net.jqwik.api.constraints.DoubleRange;
import net.jqwik.api.constraints.IntRange;
import org.mockito.Mockito;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Property-based tests for prefetch behaviour in {@link SegmentedIdGenerator}.
 *
 * P4 – Validates: Requirements 7.2, 7.4
 *   Prefetch is triggered exactly once when utilisation crosses the threshold,
 *   and not again while a fetch is in progress.
 */
class SegmentPrefetchPropertyTest {

    /**
     * Builds a MongoTemplate mock that counts findAndModify invocations and
     * simulates an atomic counter increment, optionally blocking on a latch
     * to simulate a slow in-progress fetch.
     */
    private MongoTemplate mockMongoTemplate(int segmentSize,
                                            AtomicInteger callCount,
                                            CountDownLatch blockLatch) {
        AtomicLong counter = new AtomicLong(0);
        MongoTemplate mongo = Mockito.mock(MongoTemplate.class);

        when(mongo.findAndModify(
                any(Query.class),
                any(Update.class),
                any(FindAndModifyOptions.class),
                eq(PartyIdCounter.class)
        )).thenAnswer(invocation -> {
            int call = callCount.incrementAndGet();
            // Block the second call (the async prefetch) if a latch is provided,
            // simulating a slow in-flight fetch so we can verify no third call occurs.
            if (blockLatch != null && call == 2) {
                try {
                    blockLatch.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            long newValue = counter.addAndGet(segmentSize);
            return new PartyIdCounter("INDIVIDUAL", newValue);
        });

        return mongo;
    }

    /**
     * P4a: Prefetch is triggered exactly once when utilisation crosses the threshold.
     *
     * Strategy:
     * - Create a generator with a known segmentSize and prefetchThreshold.
     * - Call nextId() enough times to cross the threshold.
     * - Wait briefly for the async prefetch to complete.
     * - Assert findAndModify was called exactly twice:
     *   once for the initial segment on startup, once for the prefetch.
     *
     * Validates: Requirements 7.2, 7.4
     */
    @Property(tries = 30)
    void p4a_prefetchTriggeredExactlyOnceWhenThresholdCrossed(
            @ForAll @IntRange(min = 50, max = 500) int segmentSize,
            @ForAll @DoubleRange(min = 0.5, max = 0.9) double prefetchThreshold
    ) throws InterruptedException {

        AtomicInteger callCount = new AtomicInteger(0);
        MongoTemplate mongo = mockMongoTemplate(segmentSize, callCount, null);

        SegmentedIdGenerator generator = new SegmentedIdGenerator(
                "INDIVIDUAL",
                segmentSize,
                prefetchThreshold,
                3,
                0L,
                mongo
        );
        generator.init();

        // Drain IDs until we cross the prefetch threshold
        int callsToThreshold = (int) Math.ceil(segmentSize * prefetchThreshold) + 1;
        for (int i = 0; i < callsToThreshold; i++) {
            generator.nextId();
        }

        // Give the async prefetch thread time to complete
        long deadline = System.currentTimeMillis() + 3_000;
        while (!generator.isNextSegmentReady() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }

        // Exactly 2 MongoDB calls: 1 for startup segment + 1 for the prefetch
        assertThat(callCount.get())
                .as("findAndModify should be called exactly twice: once on init, once for prefetch")
                .isEqualTo(2);
    }

    /**
     * P4b: No duplicate prefetch is triggered while a fetch is already in progress.
     *
     * Strategy:
     * - Use a blocking latch to hold the async prefetch thread mid-flight.
     * - While the prefetch is blocked, call nextId() many more times (well past threshold).
     * - Assert findAndModify is still only called twice (no extra prefetch sneaks in).
     * - Release the latch and verify the count remains at 2.
     *
     * Validates: Requirements 7.4
     */
    @Property(tries = 20)
    void p4b_noDuplicatePrefetchWhileFetchInProgress(
            @ForAll @IntRange(min = 50, max = 500) int segmentSize,
            @ForAll @DoubleRange(min = 0.5, max = 0.85) double prefetchThreshold
    ) throws InterruptedException {

        AtomicInteger callCount = new AtomicInteger(0);
        // Latch that keeps the async prefetch blocked until we release it
        CountDownLatch blockLatch = new CountDownLatch(1);
        MongoTemplate mongo = mockMongoTemplate(segmentSize, callCount, blockLatch);

        SegmentedIdGenerator generator = new SegmentedIdGenerator(
                "INDIVIDUAL",
                segmentSize,
                prefetchThreshold,
                3,
                0L,
                mongo
        );
        generator.init();

        // Cross the threshold to trigger the prefetch (which will block on the latch)
        int callsToThreshold = (int) Math.ceil(segmentSize * prefetchThreshold) + 1;
        for (int i = 0; i < callsToThreshold; i++) {
            generator.nextId();
        }

        // Wait until the async prefetch has started (call 2 is in progress / blocked)
        long deadline = System.currentTimeMillis() + 3_000;
        while (callCount.get() < 2 && System.currentTimeMillis() < deadline) {
            Thread.sleep(5);
        }

        // While the prefetch is blocked, call nextId() many more times past the threshold.
        // None of these should trigger an additional prefetch.
        int extraCalls = (int) (segmentSize * (1.0 - prefetchThreshold)) / 2;
        for (int i = 0; i < Math.max(extraCalls, 5); i++) {
            generator.nextId();
        }

        // Still exactly 2 calls — no duplicate prefetch was triggered
        assertThat(callCount.get())
                .as("No duplicate prefetch should be triggered while a fetch is already in progress")
                .isEqualTo(2);

        // Release the blocked prefetch so the generator can clean up
        blockLatch.countDown();
    }
}
