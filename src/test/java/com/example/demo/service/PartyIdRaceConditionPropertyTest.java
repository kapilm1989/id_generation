package com.example.demo.service;

import com.example.demo.audit.AuditLogWriter;
import com.example.demo.dto.PartyRequest;
import com.example.demo.generator.SegmentedIdGenerator;
import com.example.demo.generator.SegmentedIdGeneratorFactory;
import com.example.demo.model.PartyRecord;
import com.example.demo.repository.PartyRepository;
import com.mongodb.MongoWriteException;
import com.mongodb.ServerAddress;
import com.mongodb.WriteError;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;
import org.bson.BsonDocument;
import org.bson.Document;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * P7 – Under concurrent calls with the same inputs, all threads receive the same partyId.
 * Validates: Requirements 5.1–5.4
 */
class PartyIdRaceConditionPropertyTest {

    @SuppressWarnings("unchecked")
    @Property
    void p7_concurrentCallsReturnSamePartyId(
            @ForAll("partyTypes") String partyType,
            @ForAll @IntRange(min = 2, max = 20) int threadCount
    ) throws InterruptedException {
        String sourceSystemIdentifierId = "SRC-ID-001";
        String sourceSystem = "TEST-SYSTEM";

        PartyRepository partyRepository = mock(PartyRepository.class);
        SegmentedIdGeneratorFactory generatorFactory = mock(SegmentedIdGeneratorFactory.class);
        AuditLogWriter auditLogWriter = mock(AuditLogWriter.class);

        MongoCollection<Document> collection = Mockito.mock(MongoCollection.class);
        MongoDatabase mongoDatabase = Mockito.mock(MongoDatabase.class);
        when(mongoDatabase.getCollection(anyString())).thenReturn(collection);

        SegmentedIdGenerator generator = mock(SegmentedIdGenerator.class);
        when(generatorFactory.getGenerator(partyType)).thenReturn(generator);
        when(generator.nextId()).thenReturn(42L);

        char prefix = "INDIVIDUAL".equals(partyType) ? '0' : '9';
        String winningPartyId = prefix + String.format("%09d", 42L);
        PartyRecord winningRecord = new PartyRecord(
                winningPartyId, partyType, sourceSystem, sourceSystemIdentifierId, Instant.now());

        AtomicReference<PartyRecord> persistedRecord = new AtomicReference<>(null);
        AtomicBoolean firstCallDone = new AtomicBoolean(false);

        when(partyRepository.findBySourceSystemIdentifierIdAndSourceSystem(
                eq(sourceSystemIdentifierId), eq(sourceSystem)))
                .thenAnswer(inv -> Optional.ofNullable(persistedRecord.get()));

        when(collection.findOneAndUpdate(any(org.bson.conversions.Bson.class), any(org.bson.conversions.Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenAnswer(inv -> {
                    if (firstCallDone.compareAndSet(false, true)) {
                        persistedRecord.set(winningRecord);
                        return new Document("partyId", winningPartyId)
                                .append("partyType", partyType)
                                .append("sourceSystem", sourceSystem)
                                .append("sourceSystemIdentifierId", sourceSystemIdentifierId)
                                .append("createdAt", Instant.now().toString());
                    }
                    // Simulate duplicate key error for losing threads
                    throw new MongoWriteException(
                            new WriteError(11000, "E11000 duplicate key", new BsonDocument()),
                            new ServerAddress());
                });

        doNothing().when(auditLogWriter).write(any());

        PartyIdService service = new PartyIdService(
                partyRepository, generatorFactory, auditLogWriter, mongoDatabase);

        PartyRequest request = new PartyRequest(sourceSystemIdentifierId, sourceSystem, partyType);

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CyclicBarrier barrier = new CyclicBarrier(threadCount);
        List<Future<String>> futures = new ArrayList<>(threadCount);

        for (int i = 0; i < threadCount; i++) {
            futures.add(executor.submit(() -> {
                barrier.await();
                return service.getOrCreate(request).partyId();
            }));
        }

        executor.shutdown();
        executor.awaitTermination(10, TimeUnit.SECONDS);

        List<String> results = new ArrayList<>(threadCount);
        for (Future<String> future : futures) {
            try {
                results.add(future.get());
            } catch (ExecutionException e) {
                throw new AssertionError("Thread threw unexpected exception: " + e.getCause(), e.getCause());
            }
        }

        assertThat(results).hasSize(threadCount);
        Set<String> distinctIds = Set.copyOf(results);
        assertThat(distinctIds).as("All threads must receive the same partyId").hasSize(1);
        assertThat(distinctIds.iterator().next()).isEqualTo(winningPartyId);
    }

    @Provide
    Arbitrary<String> partyTypes() {
        return Arbitraries.of("INDIVIDUAL", "ORGANISATION");
    }
}
