package com.example.demo.generator;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;
import org.bson.Document;
import org.mockito.Mockito;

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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * P3 – No two calls to nextId() for the same PartyType return the same value under concurrent load.
 * Validates: Requirements 5.5, 8.1, 8.2
 */
class SegmentedIdGeneratorPropertyTest {

    @SuppressWarnings("unchecked")
    private MongoDatabase mockDatabase(int segmentSize) {
        AtomicLong counter = new AtomicLong(0);
        MongoCollection<Document> collection = Mockito.mock(MongoCollection.class);
        MongoDatabase db = Mockito.mock(MongoDatabase.class);
        when(db.getCollection(anyString())).thenReturn(collection);
        when(collection.findOneAndUpdate(any(org.bson.conversions.Bson.class), any(org.bson.conversions.Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenAnswer(inv -> {
                    long newValue = counter.addAndGet(segmentSize);
                    return new Document("partyType", "INDIVIDUAL").append("currentValue", newValue);
                });
        return db;
    }

    @Property(tries = 30)
    void p3_noDuplicateIdsUnderConcurrentLoad(
            @ForAll @IntRange(min = 10, max = 200) int segmentSize,
            @ForAll @IntRange(min = 2, max = 16) int threadCount,
            @ForAll @IntRange(min = 1, max = 50) int callsPerThread
    ) throws InterruptedException {

        SegmentedIdGenerator generator = new SegmentedIdGenerator(
                "INDIVIDUAL", segmentSize, 0.75, 3, 0L, mockDatabase(segmentSize));
        generator.init();

        int totalCalls = threadCount * callsPerThread;
        ConcurrentLinkedQueue<Long> results = new ConcurrentLinkedQueue<>();
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch go    = new CountDownLatch(1);
        CountDownLatch done  = new CountDownLatch(threadCount);

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    go.await();
                    for (int j = 0; j < callsPerThread; j++) results.add(generator.nextId());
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
                .as("All threads should complete within 30 seconds").isTrue();
        executor.shutdown();

        List<Long> ids = new ArrayList<>(results);
        assertThat(ids).hasSize(totalCalls);
        assertThat(new HashSet<>(ids))
                .as("No two nextId() calls should return the same value")
                .hasSameSizeAs(ids);
    }
}
