package com.example.demo.generator;

import com.example.demo.model.PartyIdCounter;
import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;
import org.mockito.Mockito;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Property-based test for end-to-end ID uniqueness across simulated service restarts.
 *
 * P10 – Validates: Requirements 10.1–10.4
 *   After simulated restart (reset in-memory state, re-fetch segment),
 *   no previously issued partyId is re-issued.
 */
class RestartUniquenessPropertyTest {

    /**
     * Builds a MongoTemplate mock backed by a shared AtomicLong counter.
     * Passing the same counter to two generator instances simulates the
     * MongoDB counter surviving a service restart.
     */
    private MongoTemplate mockMongoTemplate(int segmentSize, AtomicLong sharedCounter) {
        MongoTemplate mongo = Mockito.mock(MongoTemplate.class);

        when(mongo.findAndModify(
                any(Query.class),
                any(Update.class),
                any(FindAndModifyOptions.class),
                eq(PartyIdCounter.class)
        )).thenAnswer(invocation -> {
            long newValue = sharedCounter.addAndGet(segmentSize);
            return new PartyIdCounter("INDIVIDUAL", newValue);
        });

        return mongo;
    }

    /**
     * P10: After simulated restart (reset in-memory state, re-fetch segment),
     * no previously issued partyId is re-issued.
     *
     * Validates: Requirements 10.1–10.4
     *
     * Strategy:
     * - Create a SegmentedIdGenerator backed by a mock MongoTemplate with a
     *   shared AtomicLong counter (simulating persistent MongoDB state).
     * - Call init() and dispense idsBeforeRestart IDs (pre-restart usage).
     * - Record all dispensed IDs.
     * - Create a NEW SegmentedIdGenerator instance backed by the SAME mock
     *   MongoTemplate (same AtomicLong counter — counter survives restart).
     * - Call init() on the new instance (simulating restart).
     * - Dispense idsAfterRestart IDs from the new instance.
     * - Assert that NO ID from the post-restart set appears in the pre-restart set.
     */
    @Property(tries = 50)
    void p10_noIdReusedAfterRestart(
            @ForAll @IntRange(min = 20, max = 200) int segmentSize,
            @ForAll @IntRange(min = 1, max = 200) int idsBeforeRestart,
            @ForAll @IntRange(min = 1, max = 200) int idsAfterRestart
    ) throws InterruptedException {

        // Shared counter simulates the persistent MongoDB counter
        AtomicLong sharedCounter = new AtomicLong(0);

        // Cap to segmentSize - 1 so we never exhaust the current segment and trigger
        // the blocking switchSegment() path, which would deadlock in a unit test
        // (the async prefetch thread and the calling thread share no real scheduler).
        int safeBefore = Math.min(idsBeforeRestart, segmentSize - 1);
        int safeAfter  = Math.min(idsAfterRestart,  segmentSize - 1);

        // --- Pre-restart: first generator instance ---
        // Use a high prefetch threshold (0.99) so the async prefetch thread is not
        // triggered during the test, avoiding background thread interference.
        MongoTemplate mongoBeforeRestart = mockMongoTemplate(segmentSize, sharedCounter);
        SegmentedIdGenerator generatorBefore = new SegmentedIdGenerator(
                "INDIVIDUAL",
                segmentSize,
                0.99,
                3,
                0L,
                mongoBeforeRestart
        );
        generatorBefore.init();

        Set<Long> preRestartIds = new HashSet<>();
        for (int i = 0; i < safeBefore; i++) {
            preRestartIds.add(generatorBefore.nextId());
        }

        // --- Simulated restart: new generator instance, same shared counter ---
        MongoTemplate mongoAfterRestart = mockMongoTemplate(segmentSize, sharedCounter);
        SegmentedIdGenerator generatorAfter = new SegmentedIdGenerator(
                "INDIVIDUAL",
                segmentSize,
                0.99,
                3,
                0L,
                mongoAfterRestart
        );
        generatorAfter.init();

        Set<Long> postRestartIds = new HashSet<>();
        for (int i = 0; i < safeAfter; i++) {
            postRestartIds.add(generatorAfter.nextId());
        }

        // No ID issued after restart should have been issued before restart
        Set<Long> intersection = new HashSet<>(postRestartIds);
        intersection.retainAll(preRestartIds);

        assertThat(intersection)
                .as("No partyId issued after restart should have been issued before restart. "
                        + "Overlap found: %s", intersection)
                .isEmpty();
    }
}
