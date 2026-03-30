package com.example.demo.generator;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import net.jqwik.api.*;
import net.jqwik.api.constraints.DoubleRange;
import net.jqwik.api.constraints.IntRange;
import org.bson.Document;
import org.mockito.Mockito;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * P4 – Prefetch is triggered exactly once when utilisation crosses the threshold,
 * and not again while a fetch is in progress.
 * Validates: Requirements 7.2, 7.4
 */
class SegmentPrefetchPropertyTest {

    @SuppressWarnings("unchecked")
    private MongoDatabase mockDatabase(int segmentSize, AtomicInteger callCount, CountDownLatch blockLatch) {
        AtomicLong counter = new AtomicLong(0);
        MongoCollection<Document> collection = Mockito.mock(MongoCollection.class);
        MongoDatabase db = Mockito.mock(MongoDatabase.class);
        when(db.getCollection(anyString())).thenReturn(collection);
        when(collection.findOneAndUpdate(any(org.bson.conversions.Bson.class), any(org.bson.conversions.Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenAnswer(inv -> {
                    int call = callCount.incrementAndGet();
                    if (blockLatch != null && call == 2) {
                        try { blockLatch.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    }
                    long newValue = counter.addAndGet(segmentSize);
                    return new Document("partyType", "INDIVIDUAL").append("currentValue", newValue);
                });
        return db;
    }

    @Property(tries = 30)
    void p4a_prefetchTriggeredExactlyOnceWhenThresholdCrossed(
            @ForAll @IntRange(min = 50, max = 500) int segmentSize,
            @ForAll @DoubleRange(min = 0.5, max = 0.9) double prefetchThreshold
    ) throws InterruptedException {

        AtomicInteger callCount = new AtomicInteger(0);
        SegmentedIdGenerator generator = new SegmentedIdGenerator(
                "INDIVIDUAL", segmentSize, prefetchThreshold, 3, 0L,
                mockDatabase(segmentSize, callCount, null));
        generator.init();

        int callsToThreshold = (int) Math.ceil(segmentSize * prefetchThreshold) + 1;
        for (int i = 0; i < callsToThreshold; i++) generator.nextId();

        long deadline = System.currentTimeMillis() + 3_000;
        while (!generator.isNextSegmentReady() && System.currentTimeMillis() < deadline) Thread.sleep(10);

        assertThat(callCount.get())
                .as("findOneAndUpdate should be called exactly twice: once on init, once for prefetch")
                .isEqualTo(2);
    }

    @Property(tries = 20)
    void p4b_noDuplicatePrefetchWhileFetchInProgress(
            @ForAll @IntRange(min = 50, max = 500) int segmentSize,
            @ForAll @DoubleRange(min = 0.5, max = 0.85) double prefetchThreshold
    ) throws InterruptedException {

        AtomicInteger callCount = new AtomicInteger(0);
        CountDownLatch blockLatch = new CountDownLatch(1);
        SegmentedIdGenerator generator = new SegmentedIdGenerator(
                "INDIVIDUAL", segmentSize, prefetchThreshold, 3, 0L,
                mockDatabase(segmentSize, callCount, blockLatch));
        generator.init();

        int callsToThreshold = (int) Math.ceil(segmentSize * prefetchThreshold) + 1;
        for (int i = 0; i < callsToThreshold; i++) generator.nextId();

        long deadline = System.currentTimeMillis() + 3_000;
        while (callCount.get() < 2 && System.currentTimeMillis() < deadline) Thread.sleep(5);

        int extraCalls = (int) (segmentSize * (1.0 - prefetchThreshold)) / 2;
        for (int i = 0; i < Math.max(extraCalls, 5); i++) generator.nextId();

        assertThat(callCount.get())
                .as("No duplicate prefetch should be triggered while a fetch is already in progress")
                .isEqualTo(2);

        blockLatch.countDown();
    }
}
