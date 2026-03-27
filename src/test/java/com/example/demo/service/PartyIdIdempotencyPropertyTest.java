package com.example.demo.service;

import com.example.demo.audit.AuditLogWriter;
import com.example.demo.dto.PartyRequest;
import com.example.demo.generator.SegmentedIdGenerator;
import com.example.demo.generator.SegmentedIdGeneratorFactory;
import com.example.demo.model.PartyRecord;
import com.example.demo.repository.PartyRepository;
import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.NotBlank;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Property-based test for Party ID idempotency.
 *
 * P6 – Validates: Requirements 2.1–2.4, 5.6
 *   Calling {@code getOrCreate} N times with the same
 *   {@code (sourceSystemIdentifierId, sourceSystem)} always returns the same {@code partyId}.
 */
class PartyIdIdempotencyPropertyTest {

    /**
     * P6: Repeated calls to {@code getOrCreate} with the same inputs always return the same partyId.
     *
     * <p><b>Validates: Requirements 2.1–2.4, 5.6</b>
     */
    @Property
    void p6_getOrCreateIsIdempotent(
            @ForAll @NotBlank String sourceSystemIdentifierId,
            @ForAll @NotBlank String sourceSystem,
            @ForAll("partyTypes") String partyType,
            @ForAll @IntRange(min = 2, max = 10) int n
    ) {
        // --- Set up mocks ---
        PartyRepository partyRepository = mock(PartyRepository.class);
        SegmentedIdGeneratorFactory generatorFactory = mock(SegmentedIdGeneratorFactory.class);
        AuditLogWriter auditLogWriter = mock(AuditLogWriter.class);
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);

        SegmentedIdGenerator generator = mock(SegmentedIdGenerator.class);
        when(generatorFactory.getGenerator(partyType)).thenReturn(generator);
        when(generator.nextId()).thenReturn(42L);

        // Holds the PartyRecord created on the first call
        AtomicReference<PartyRecord> storedRecord = new AtomicReference<>();

        // First call: repository returns empty → triggers creation
        // Subsequent calls: repository returns the stored record
        when(partyRepository.findBySourceSystemIdentifierIdAndSourceSystem(
                eq(sourceSystemIdentifierId), eq(sourceSystem)))
                .thenAnswer(inv -> {
                    PartyRecord record = storedRecord.get();
                    return record == null ? Optional.empty() : Optional.of(record);
                });

        // MongoTemplate.findAndModify returns the newly created record
        when(mongoTemplate.findAndModify(any(), any(), any(), eq(PartyRecord.class)))
                .thenAnswer(inv -> {
                    // Build the expected partyId using the same formatting logic as the service
                    char prefix = "INDIVIDUAL".equals(partyType) ? '0' : '9';
                    String partyId = prefix + String.format("%09d", 42L);
                    PartyRecord created = new PartyRecord(
                            partyId, partyType, sourceSystem, sourceSystemIdentifierId, Instant.now());
                    storedRecord.compareAndSet(null, created);
                    return storedRecord.get();
                });

        doNothing().when(auditLogWriter).write(any());

        PartyIdService service = new PartyIdService(
                partyRepository, generatorFactory, auditLogWriter, mongoTemplate);

        PartyRequest request = new PartyRequest(sourceSystemIdentifierId, sourceSystem, partyType);

        // --- Exercise: call getOrCreate N times ---
        String firstResult = service.getOrCreate(request).partyId();

        for (int i = 1; i < n; i++) {
            String result = service.getOrCreate(request).partyId();
            assertThat(result)
                    .as("Call %d must return the same partyId as the first call", i + 1)
                    .isEqualTo(firstResult);
        }

        // The generator should only have been called once (on the first call)
        verify(generator, times(1)).nextId();
    }

    @Provide
    Arbitrary<String> partyTypes() {
        return Arbitraries.of("INDIVIDUAL", "ORGANISATION");
    }
}
