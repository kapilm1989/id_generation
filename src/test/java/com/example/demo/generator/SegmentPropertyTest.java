package com.example.demo.generator;

import net.jqwik.api.*;
import net.jqwik.api.constraints.LongRange;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Property-based tests for {@link Segment}.
 *
 * P1 – Validates: Requirements 8.2
 *   Every sequence number within a reserved segment is dispensed at most once
 *   across all concurrent threads.
 *
 * P2 – Validates: Requirements 6.1, 8.2
 *   nextValue() never returns a value outside [start, end).
 */
class SegmentPropertyTest {

    // -----------------------------------------------------------------------
    // P1: no duplicate values across concurrent threads
    // -----------------------------------------------------------------------

    /**
     * P1: Every sequence number within a reserved segment is dispensed at most once
     * across all concurrent threads.
     *
     * Validates: Requirements 8.2
     */
    @Property(tries = 50)
    void p1_noDuplicatesAcrossConcurrentThreads(
            @ForAll @LongRange(min = 0, max = 1_000_000) long start,
            @ForAll @LongRange(min = 1, max = 500) long size,
            @ForAll @LongRange(min = 2, max = 16) long threadCount) throws InterruptedException {

        long end = start + size;
        Segment segment = new Segment(start, end);

        ConcurrentLinkedQueue<Long> results = new ConcurrentLinkedQueue<>();
        int threads = (int) threadCount;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    go.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                // Each thread drains the segment completely
                long val;
                while ((val = segment.nextValue()) != -1L) {
                    results.add(val);
                }
                done.countDown();
            });
        }

        ready.await();
        go.countDown();
        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();

        // Exclude sentinel -1 values and assert no duplicates
        List<Long> values = new ArrayList<>(results);
        Set<Long> unique = new HashSet<>(values);
        assertThat(unique).hasSameSizeAs(values);
    }

    // -----------------------------------------------------------------------
    // P2: every returned value is within [start, end)
    // -----------------------------------------------------------------------

    /**
     * P2: nextValue() never returns a value outside [start, end).
     *
     * Validates: Requirements 6.1, 8.2
     */
    @Property(tries = 200)
    void p2_allReturnedValuesWithinBounds(
            @ForAll @LongRange(min = 0, max = 1_000_000) long start,
            @ForAll @LongRange(min = 1, max = 1000) long size) {

        long end = start + size;
        Segment segment = new Segment(start, end);

        long val;
        while ((val = segment.nextValue()) != -1L) {
            assertThat(val).isGreaterThanOrEqualTo(start);
            assertThat(val).isLessThan(end);
        }

        // After exhaustion, further calls must still return -1 (not out-of-bounds)
        assertThat(segment.nextValue()).isEqualTo(-1L);
    }
}
