package com.example.demo.service;

import com.example.demo.audit.AuditLogWriter;
import com.example.demo.dto.PartyRequest;
import com.example.demo.exception.ServiceUnavailableException;
import com.example.demo.filter.CorrelationIdFilter;
import com.example.demo.generator.SegmentedIdGeneratorFactory;
import com.example.demo.model.AuditEntry;
import com.example.demo.model.PartyRecord;
import com.example.demo.repository.MongoMapper;
import com.example.demo.repository.PartyRepository;
import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.Updates;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.time.Instant;
import java.util.UUID;

@Service
public class PartyIdService {

    private static final Logger log = LoggerFactory.getLogger(PartyIdService.class);
    private static final String INDIVIDUAL   = "INDIVIDUAL";
    private static final String ORGANISATION = "ORGANISATION";
    private static final int    ID_LENGTH    = 10;

    private final PartyRepository partyRepository;
    private final SegmentedIdGeneratorFactory generatorFactory;
    private final AuditLogWriter auditLogWriter;
    private final MongoCollection<Document> partyCollection;

    public PartyIdService(PartyRepository partyRepository,
                          SegmentedIdGeneratorFactory generatorFactory,
                          AuditLogWriter auditLogWriter,
                          MongoDatabase mongoDatabase) {
        this.partyRepository  = partyRepository;
        this.generatorFactory = generatorFactory;
        this.auditLogWriter   = auditLogWriter;
        this.partyCollection  = mongoDatabase.getCollection("party_registry");
    }

    public PartyResult getOrCreate(PartyRequest request) {
        String correlationId = resolveCorrelationId();

        // Step 1: idempotency check
        var existing = partyRepository.findBySourceSystemIdentifierIdAndSourceSystem(
                request.getSourceIdentifierId(), request.getSourceSystem());
        if (existing.isPresent()) {
            PartyRecord record = existing.get();
            writeAudit(record.getPartyId(), record.getPartyType(),
                    request.getSourceSystem(), request.getSourceIdentifierId(),
                    correlationId, AuditEntry.Outcome.EXISTING_RETURNED);
            return new PartyResult(record.getPartyId(), correlationId);
        }

        // Step 2: generate new ID
        String partyType = request.getPartyType();
        long sequence = generatorFactory.getGenerator(partyType).nextId();
        String partyId = formatPartyId(partyType, sequence);

        // Step 3: atomic upsert
        PartyRecord persisted = upsertPartyRecord(partyId, partyType, request, correlationId);

        writeAudit(persisted.getPartyId(), persisted.getPartyType(),
                request.getSourceSystem(), request.getSourceIdentifierId(),
                correlationId, AuditEntry.Outcome.CREATED);

        return new PartyResult(persisted.getPartyId(), correlationId);
    }

    public record PartyResult(String partyId, String correlationId) {}

    private String formatPartyId(String partyType, long sequence) {
        char prefix = switch (partyType) {
            case INDIVIDUAL   -> '0';
            case ORGANISATION -> '9';
            default -> throw new IllegalArgumentException("Unknown partyType: " + partyType);
        };
        return prefix + String.format("%0" + (ID_LENGTH - 1) + "d", sequence);
    }

    private PartyRecord upsertPartyRecord(String partyId, String partyType,
                                          PartyRequest request, String correlationId) {
        try {
            Document result = partyCollection.findOneAndUpdate(
                    Filters.and(
                            Filters.eq("sourceSystemIdentifierId", request.getSourceIdentifierId()),
                            Filters.eq("sourceSystem", request.getSourceSystem())
                    ),
                    Updates.combine(
                            Updates.setOnInsert("partyId",                  partyId),
                            Updates.setOnInsert("partyType",                partyType),
                            Updates.setOnInsert("sourceSystem",             request.getSourceSystem()),
                            Updates.setOnInsert("sourceSystemIdentifierId", request.getSourceIdentifierId()),
                            Updates.setOnInsert("createdAt",                Instant.now().toString())
                    ),
                    new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER)
            );
            if (result == null) return fetchExisting(request);
            return MongoMapper.toPartyRecord(result);
        } catch (MongoWriteException e) {
            // Duplicate key — race condition: another thread won the upsert
            log.warn("[{}] Duplicate key during upsert for sourceIdentifierId={} sourceSystem={}",
                    correlationId, request.getSourceIdentifierId(), request.getSourceSystem());
            return fetchExisting(request);
        }
    }

    private PartyRecord fetchExisting(PartyRequest request) {
        return partyRepository
                .findBySourceSystemIdentifierIdAndSourceSystem(
                        request.getSourceIdentifierId(), request.getSourceSystem())
                .orElseThrow(() -> new ServiceUnavailableException(
                        "Party record not found after duplicate key error"));
    }

    private void writeAudit(String partyId, String partyType, String sourceSystem,
                             String sourceIdentifierId, String correlationId,
                             AuditEntry.Outcome outcome) {
        try {
            auditLogWriter.write(new AuditEntry(
                    partyId, partyType, sourceSystem, sourceIdentifierId,
                    Instant.now(), correlationId, outcome));
        } catch (Exception e) {
            log.error("Failed to write audit entry for partyId={}: {}", partyId, e.getMessage(), e);
        }
    }

    private String resolveCorrelationId() {
        try {
            RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                Object attr = attrs.getAttribute(
                        CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE,
                        RequestAttributes.SCOPE_REQUEST);
                if (attr instanceof String s && !s.isBlank()) return s;
            }
        } catch (Exception ignored) {}
        String mdcValue = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (mdcValue != null && !mdcValue.isBlank()) return mdcValue;
        return UUID.randomUUID().toString();
    }
}
