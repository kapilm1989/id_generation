package com.example.demo.service;

import com.example.demo.audit.AuditLogWriter;
import com.example.demo.dto.PartyRequest;
import com.example.demo.generator.SegmentedIdGenerator;
import com.example.demo.generator.SegmentedIdGeneratorFactory;
import com.example.demo.model.PartyRecord;
import com.example.demo.repository.PartyRepository;
import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;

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
 * Property-based test for race condition handling in PartyIdService.
 *
 * P7 – Validates: Requirements 5.1–5.4
 *   Under concurrent calls with the same {@code (sourceSystemIdentifierId, sourceSystem)},
 *   all threads receive the same {@code partyId} and exactly one {@code PartyRecord} exists
 *   in the registry.
 */
class PartyIdRaceConditionPropertyTest {

    /**
     * P7: Under concurrent calls with the same inputs, all threads receive the same partyId.
     *
     * <p>Simulates the race condition path: all threads see no existing record initially,
     * only the first findAndModify succeeds, subsequent ones throw DuplicateKeyException,
     * and losing threads fall back to fetching the winning thread's record.
     *
     * <p><b>Validates: Requirements 5.1–5.4</b>
     */
    @Property
    void p7_concurrentCallsReturnSamePartyId(
            @ForAll("partyTypes") String partyType,
            @ForAll @IntRange(min = 2, max = 20) int threadCount
    ) throws InterruptedException {
        // Fixed inputs so all threads use the same (sourceSystemIdentifierId, sourceSystem)
        String sourceSystemIdentifierId = "SRC-ID-001";
        String sourceSystem = "TEST-SYSTEM";

        // --- Set up mocks ---
        PartyRepository partyRepository = mock(PartyRepository.class);
        SegmentedIdGeneratorFactory generatorFactory = mock(SegmentedIdGeneratorFactory.class);
        AuditLogWriter auditLogWriter = mock(AuditLogWriter.class);
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);

        SegmentedIdGenerator generator = mock(SegmentedIdGenerator.class);
        when(generatorFactory.getGenerator(partyType)).thenReturn(generator);
        when(generator.nextId()).thenReturn(42L);

        // Build the winning record that the "first" thread creates
        char prefix = "INDIVIDUAL".equals(partyType) ? '0' : '9';
        String winningPartyId = prefix + String.format("%09d", 42L);
        PartyRecord winningRecord = new PartyRecord(
                winningPartyId, partyType, sourceSystem, sourceSystemIdentifierId, Instant.now());

        // Holds the winning record once the first findAndModify succeeds
        AtomicReference<PartyRecord> persistedRecord = new AtomicReference<>(null);

        // Track whether findAndModify has been called yet (first call wins)
        AtomicBoolean firstCallDone = new AtomicBoolean(false);

        // findBySourceSystem: returns empty until the winning thread persists, then returns the record
        when(partyRepository.findBySourceSystemIdentifierIdAndSourceSystem(
                eq(sourceSystemIdentifierId), eq(sourceSystem)))
                .thenAnswer(inv -> Optional.ofNullable(persistedRecord.get()));

        // findAndModify: first call succeeds, all subsequent calls throw DuplicateKeyException
        when(mongoTemplate.findAndModify(any(), any(), any(), eq(PartyRecord.class)))
                .thenAnswer(inv -> {
                    if (firstCallDone.compareAndSet(false, true)) {
                        // Winning thread: publish the record so losing threads can find it
                        persistedRecord.set(winningRecord);
                        return winningRecord;
                    }
                    // Losing threads: simulate duplicate key from concurrent upsert
                    throw new DuplicateKeyException("E11000 duplicate key error");
                });

        doNothing().when(auditLogWriter).write(any());

        PartyIdService service = new PartyIdService(
                partyRepository, generatorFactory, auditLogWriter, mongoTemplate);

        PartyRequest request = new PartyRequest(sourceSystemIdentifierId, sourceSystem, partyType);

        // --- Spin up threadCount concurrent threads ---
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CyclicBarrier barrier = new CyclicBarrier(threadCount); // all start at the same time
        List<Future<String>> futures = new ArrayList<>(threadCount);

        for (int i = 0; i < threadCount; i++) {
            futures.add(executor.submit(() -> {
                barrier.await(); // synchronise start to maximise concurrency
                return service.getOrCreate(request).partyId();
            }));
        }

        executor.shutdown();
        executor.awaitTermination(10, TimeUnit.SECONDS);

        // --- Collect results ---
        List<String> results = new ArrayList<>(threadCount);
        for (Future<String> future : futures) {
            try {
                results.add(future.get());
            } catch (ExecutionException e) {
                throw new AssertionError("Thread threw unexpected exception: " + e.getCause(), e.getCause());
            }
        }

        // --- Assert: all threads received the same non-null, non-empty partyId ---
        assertThat(results).hasSize(threadCount);

        for (String partyId : results) {
            assertThat(partyId)
                    .as("partyId must be non-null and non-empty")
                    .isNotNull()
                    .isNotEmpty();
        }

        Set<String> distinctIds = Set.copyOf(results);
        assertThat(distinctIds)
                .as("All %d threads must receive the same partyId, but got: %s", threadCount, distinctIds)
                .hasSize(1);

        assertThat(distinctIds.iterator().next())
                .as("The single partyId must equal the winning record's partyId")
                .isEqualTo(winningPartyId);
    }

    @Provide
    Arbitrary<String> partyTypes() {
        return Arbitraries.of("INDIVIDUAL", "ORGANISATION");
    }
}
