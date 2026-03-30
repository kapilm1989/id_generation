package com.example.demo.generator;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;
import org.bson.Document;
import org.mockito.Mockito;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * P10 – After simulated restart, no previously issued partyId is re-issued.
 * Validates: Requirements 10.1–10.4
 */
class RestartUniquenessPropertyTest {

    @SuppressWarnings("unchecked")
    private MongoDatabase mockDatabase(int segmentSize, AtomicLong sharedCounter) {
        MongoCollection<Document> collection = Mockito.mock(MongoCollection.class);
        MongoDatabase db = Mockito.mock(MongoDatabase.class);
        when(db.getCollection(anyString())).thenReturn(collection);
        when(collection.findOneAndUpdate(any(org.bson.conversions.Bson.class), any(org.bson.conversions.Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenAnswer(inv -> {
                    long newValue = sharedCounter.addAndGet(segmentSize);
                    return new Document("partyType", "INDIVIDUAL").append("currentValue", newValue);
                });
        return db;
    }

    @Property(tries = 50)
    void p10_noIdReusedAfterRestart(
            @ForAll @IntRange(min = 20, max = 200) int segmentSize,
            @ForAll @IntRange(min = 1, max = 200) int idsBeforeRestart,
            @ForAll @IntRange(min = 1, max = 200) int idsAfterRestart
    ) {
        AtomicLong sharedCounter = new AtomicLong(0);
        int safeBefore = Math.min(idsBeforeRestart, segmentSize - 1);
        int safeAfter  = Math.min(idsAfterRestart,  segmentSize - 1);

        SegmentedIdGenerator generatorBefore = new SegmentedIdGenerator(
                "INDIVIDUAL", segmentSize, 0.99, 3, 0L, mockDatabase(segmentSize, sharedCounter));
        generatorBefore.init();

        Set<Long> preRestartIds = new HashSet<>();
        for (int i = 0; i < safeBefore; i++) preRestartIds.add(generatorBefore.nextId());

        SegmentedIdGenerator generatorAfter = new SegmentedIdGenerator(
                "INDIVIDUAL", segmentSize, 0.99, 3, 0L, mockDatabase(segmentSize, sharedCounter));
        generatorAfter.init();

        Set<Long> postRestartIds = new HashSet<>();
        for (int i = 0; i < safeAfter; i++) postRestartIds.add(generatorAfter.nextId());

        Set<Long> intersection = new HashSet<>(postRestartIds);
        intersection.retainAll(preRestartIds);
        assertThat(intersection)
                .as("No partyId issued after restart should have been issued before restart. Overlap: %s", intersection)
                .isEmpty();
    }
}
