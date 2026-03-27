package com.example.demo.generator;

import com.example.demo.model.PartyIdCounter;
import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;
import org.mockito.Mockito;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Property-based tests for {@link SegmentedIdGenerator}.
 *
 * P3 – Validates: Requirements 5.5, 8.1, 8.2
 *   No two calls to nextId() for the same PartyType return the same value
 *   under concurrent load.
 */
class SegmentedIdGeneratorPropertyTest {

    /**
     * Builds a MongoTemplate mock whose findAndModify simulates an atomic
     * counter increment. Each call advances the counter by {@code segmentSize}
     * and returns a PartyIdCounter reflecting the new value, exactly as the
     * real MongoDB findAndModify with returnNew=true would.
     */
    private MongoTemplate mockMongoTemplate(int segmentSize) {
        AtomicLong counter = new AtomicLong(0);
        MongoTemplate mongo = Mockito.mock(MongoTemplate.class);

        when(mongo.findAndModify(
                any(Query.class),
                any(Update.class),
                any(FindAndModifyOptions.class),
                eq(PartyIdCounter.class)
        )).thenAnswer(invocation -> {
            long newValue = counter.addAndGet(segmentSize);
            return new PartyIdCounter("INDIVIDUAL", newValue);
        });

        return mongo;
    }

    /**
     * P3: No two calls to nextId() for the same PartyType return the same value
     * under concurrent load.
     *
     * Validates: Requirements 5.5, 8.1, 8.2
     *
     * Strategy:
     * - Create a SegmentedIdGenerator backed by a mock MongoTemplate that
     *   dispenses sequential, non-overlapping segments.
     * - Spin up {@code threadCount} threads, each calling nextId() {@code callsPerThread} times.
     * - Collect all returned IDs into a concurrent queue.
     * - Assert the total set of IDs has no duplicates.
     */
    @Property(tries = 30)
    void p3_noDuplicateIdsUnderConcurrentLoad(
            @ForAll @IntRange(min = 10, max = 200) int segmentSize,
            @ForAll @IntRange(min = 2, max = 16) int threadCount,
            @ForAll @IntRange(min = 1, max = 50) int callsPerThread
    ) throws InterruptedException {

        MongoTemplate mongo = mockMongoTemplate(segmentSize);

        SegmentedIdGenerator generator = new SegmentedIdGenerator(
                "INDIVIDUAL",
                segmentSize,
                0.75,
                3,
                0L,   // zero backoff so tests run fast
                mongo
        );
        generator.init();

        int totalCalls = threadCount * callsPerThread;
        ConcurrentLinkedQueue<Long> results = new ConcurrentLinkedQueue<>();

        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch go = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threadCount);

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    go.await();
                    for (int j = 0; j < callsPerThread; j++) {
                        results.add(generator.nextId());
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        ready.await();
        go.countDown();
        assertThat(done.await(30, TimeUnit.SECONDS))
                .as("All threads should complete within 30 seconds")
                .isTrue();
        executor.shutdown();

        List<Long> ids = new ArrayList<>(results);
        Set<Long> unique = new HashSet<>(ids);

        assertThat(ids).hasSize(totalCalls);
        assertThat(unique)
                .as("No two nextId() calls should return the same value under concurrent load")
                .hasSameSizeAs(ids);
    }
}
