package com.example.demo.service;

import com.example.demo.audit.AuditLogWriter;
import com.example.demo.dto.PartyRequest;
import com.example.demo.generator.SegmentedIdGenerator;
import com.example.demo.generator.SegmentedIdGeneratorFactory;
import com.example.demo.model.PartyRecord;
import com.example.demo.repository.PartyRepository;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.NotBlank;
import org.bson.Document;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * P6 – Calling getOrCreate N times with the same inputs always returns the same partyId.
 * Validates: Requirements 2.1–2.4, 5.6
 */
class PartyIdIdempotencyPropertyTest {

    @SuppressWarnings("unchecked")
    @Property
    void p6_getOrCreateIsIdempotent(
            @ForAll @NotBlank String sourceSystemIdentifierId,
            @ForAll @NotBlank String sourceSystem,
            @ForAll("partyTypes") String partyType,
            @ForAll @IntRange(min = 2, max = 10) int n
    ) {
        PartyRepository partyRepository = mock(PartyRepository.class);
        SegmentedIdGeneratorFactory generatorFactory = mock(SegmentedIdGeneratorFactory.class);
        AuditLogWriter auditLogWriter = mock(AuditLogWriter.class);

        // Mock MongoDatabase + collection for the upsert path
        MongoCollection<Document> collection = Mockito.mock(MongoCollection.class);
        MongoDatabase mongoDatabase = Mockito.mock(MongoDatabase.class);
        when(mongoDatabase.getCollection(anyString())).thenReturn(collection);

        SegmentedIdGenerator generator = mock(SegmentedIdGenerator.class);
        when(generatorFactory.getGenerator(partyType)).thenReturn(generator);
        when(generator.nextId()).thenReturn(42L);

        AtomicReference<PartyRecord> storedRecord = new AtomicReference<>();

        when(partyRepository.findBySourceSystemIdentifierIdAndSourceSystem(
                eq(sourceSystemIdentifierId), eq(sourceSystem)))
                .thenAnswer(inv -> {
                    PartyRecord r = storedRecord.get();
                    return r == null ? Optional.empty() : Optional.of(r);
                });

        char prefix = "INDIVIDUAL".equals(partyType) ? '0' : '9';
        String partyId = prefix + String.format("%09d", 42L);

        when(collection.findOneAndUpdate(any(org.bson.conversions.Bson.class), any(org.bson.conversions.Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenAnswer(inv -> {
                    PartyRecord created = new PartyRecord(
                            partyId, partyType, sourceSystem, sourceSystemIdentifierId, Instant.now());
                    storedRecord.compareAndSet(null, created);
                    // Return BSON document representing the record
                    return new Document("partyId", partyId)
                            .append("partyType", partyType)
                            .append("sourceSystem", sourceSystem)
                            .append("sourceSystemIdentifierId", sourceSystemIdentifierId)
                            .append("createdAt", Instant.now().toString());
                });

        doNothing().when(auditLogWriter).write(any());

        PartyIdService service = new PartyIdService(
                partyRepository, generatorFactory, auditLogWriter, mongoDatabase);

        PartyRequest request = new PartyRequest(sourceSystemIdentifierId, sourceSystem, partyType);

        String firstResult = service.getOrCreate(request).partyId();
        for (int i = 1; i < n; i++) {
            String result = service.getOrCreate(request).partyId();
            assertThat(result).as("Call %d must return the same partyId", i + 1).isEqualTo(firstResult);
        }
        verify(generator, times(1)).nextId();
    }

    @Provide
    Arbitrary<String> partyTypes() {
        return Arbitraries.of("INDIVIDUAL", "ORGANISATION");
    }
}
