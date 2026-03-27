package com.example.demo.service;

import com.example.demo.audit.AuditLogWriter;
import com.example.demo.dto.PartyRequest;
import com.example.demo.exception.ServiceUnavailableException;
import com.example.demo.filter.CorrelationIdFilter;
import com.example.demo.generator.SegmentedIdGeneratorFactory;
import com.example.demo.model.AuditEntry;
import com.example.demo.model.PartyRecord;
import com.example.demo.repository.PartyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.time.Instant;
import java.util.UUID;

/**
 * Core service for idempotent Party ID lookup and generation.
 *
 * <p>Implements Requirements 1.1–1.4, 2.1–2.4, 4.1, 5.1–5.6, 13.1–13.7.
 */
@Service
public class PartyIdService {

    private static final Logger log = LoggerFactory.getLogger(PartyIdService.class);

    private static final String INDIVIDUAL   = "INDIVIDUAL";
    private static final String ORGANISATION = "ORGANISATION";
    private static final int    ID_LENGTH    = 10;

    private final PartyRepository partyRepository;
    private final SegmentedIdGeneratorFactory generatorFactory;
    private final AuditLogWriter auditLogWriter;
    private final MongoTemplate mongoTemplate;

    public PartyIdService(PartyRepository partyRepository,
                          SegmentedIdGeneratorFactory generatorFactory,
                          AuditLogWriter auditLogWriter,
                          MongoTemplate mongoTemplate) {
        this.partyRepository  = partyRepository;
        this.generatorFactory = generatorFactory;
        this.auditLogWriter   = auditLogWriter;
        this.mongoTemplate    = mongoTemplate;
    }

    /**
     * Returns an existing Party ID for the given source system identifier, or generates and
     * persists a new one if none exists. The operation is idempotent: concurrent or repeated
     * calls with the same {@code (sourceIdentifierId, sourceSystem)} always return the same
     * {@code partyId}.
     *
     * @param request the party registration request
     * @return a {@link PartyResult} containing the partyId and the resolved correlationId
     * @throws ServiceUnavailableException if the ID generator or MongoDB is unavailable
     * @throws IllegalArgumentException    if {@code partyType} is not INDIVIDUAL or ORGANISATION
     */
    public PartyResult getOrCreate(PartyRequest request) {
        String correlationId = resolveCorrelationId();

        // --- Step 1: idempotency check ---
        var existing = partyRepository.findBySourceSystemIdentifierIdAndSourceSystem(
                request.getSourceIdentifierId(), request.getSourceSystem());

        if (existing.isPresent()) {
            PartyRecord record = existing.get();
            writeAudit(record.getPartyId(), record.getPartyType(),
                    request.getSourceSystem(), request.getSourceIdentifierId(),
                    correlationId, AuditEntry.Outcome.EXISTING_RETURNED);
            return new PartyResult(record.getPartyId(), correlationId);
        }

        // --- Step 2: generate a new ID ---
        String partyType = request.getPartyType();
        long sequence = generatorFactory.getGenerator(partyType).nextId();
        String partyId = formatPartyId(partyType, sequence);

        // --- Step 3: atomic upsert via findAndModify ---
        PartyRecord persisted = upsertPartyRecord(partyId, partyType, request, correlationId);

        writeAudit(persisted.getPartyId(), persisted.getPartyType(),
                request.getSourceSystem(), request.getSourceIdentifierId(),
                correlationId, AuditEntry.Outcome.CREATED);

        return new PartyResult(persisted.getPartyId(), correlationId);
    }

    /** Carries the partyId and resolved correlationId back to the controller. */
    public record PartyResult(String partyId, String correlationId) {}

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    /**
     * Formats a raw sequence number into a 10-digit party ID with the appropriate prefix.
     * Prefix: '0' for INDIVIDUAL, '9' for ORGANISATION.
     * The remaining 9 digits are the zero-padded sequence number.
     *
     * <p>Example: sequence=42, INDIVIDUAL → "0000000042"
     */
    private String formatPartyId(String partyType, long sequence) {
        char prefix = switch (partyType) {
            case INDIVIDUAL   -> '0';
            case ORGANISATION -> '9';
            default -> throw new IllegalArgumentException(
                    "Unknown partyType: " + partyType + ". Must be INDIVIDUAL or ORGANISATION.");
        };
        // Zero-pad the sequence to fill the remaining (ID_LENGTH - 1) digits
        String paddedSequence = String.format("%0" + (ID_LENGTH - 1) + "d", sequence);
        return prefix + paddedSequence;
    }

    /**
     * Attempts an atomic upsert on {@code party_registry} using {@code $setOnInsert}.
     * If a {@link DuplicateKeyException} is raised (race condition), the already-persisted
     * record is fetched and returned instead.
     */
    private PartyRecord upsertPartyRecord(String partyId, String partyType,
                                          PartyRequest request, String correlationId) {
        Query query = Query.query(
                Criteria.where("sourceSystemIdentifierId").is(request.getSourceIdentifierId())
                        .and("sourceSystem").is(request.getSourceSystem()));

        Update update = new Update()
                .setOnInsert("partyId",                   partyId)
                .setOnInsert("partyType",                 partyType)
                .setOnInsert("sourceSystem",              request.getSourceSystem())
                .setOnInsert("sourceSystemIdentifierId",  request.getSourceIdentifierId())
                .setOnInsert("createdAt",                 Instant.now());

        FindAndModifyOptions options = FindAndModifyOptions.options()
                .upsert(true)
                .returnNew(true);

        try {
            PartyRecord result = mongoTemplate.findAndModify(query, update, options, PartyRecord.class);
            if (result == null) {
                // Shouldn't happen with returnNew=true + upsert, but guard defensively
                return fetchExisting(request);
            }
            return result;
        } catch (DuplicateKeyException e) {
            log.warn("[{}] DuplicateKeyException during upsert for sourceIdentifierId={} sourceSystem={} — " +
                     "fetching existing record", correlationId,
                     request.getSourceIdentifierId(), request.getSourceSystem());
            return fetchExisting(request);
        }
    }

    /**
     * Fetches the already-persisted record after a race condition. Throws
     * {@link ServiceUnavailableException} if the record cannot be found (should not happen
     * in practice after a duplicate-key error).
     */
    private PartyRecord fetchExisting(PartyRequest request) {
        return partyRepository
                .findBySourceSystemIdentifierIdAndSourceSystem(
                        request.getSourceIdentifierId(), request.getSourceSystem())
                .orElseThrow(() -> new ServiceUnavailableException(
                        "Party record not found after duplicate key error — possible data inconsistency"));
    }

    /**
     * Writes an audit entry, swallowing any exception so that audit failures never
     * propagate to the caller (Requirement 13.6).
     */
    private void writeAudit(String partyId, String partyType,
                             String sourceSystem, String sourceIdentifierId,
                             String correlationId, AuditEntry.Outcome outcome) {
        try {
            AuditEntry entry = new AuditEntry(
                    partyId, partyType, sourceSystem, sourceIdentifierId,
                    Instant.now(), correlationId, outcome);
            auditLogWriter.write(entry);
        } catch (Exception e) {
            log.error("Failed to write audit entry for partyId={}: {}", partyId, e.getMessage(), e);
        }
    }

    /**
     * Resolves the correlation ID from (in priority order):
     * <ol>
     *   <li>The current request attribute set by {@link CorrelationIdFilter}</li>
     *   <li>The MDC (populated by the same filter)</li>
     *   <li>A freshly generated UUID as a fallback</li>
     * </ol>
     */
    private String resolveCorrelationId() {
        try {
            RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                Object attr = attrs.getAttribute(
                        CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE,
                        RequestAttributes.SCOPE_REQUEST);
                if (attr instanceof String s && !s.isBlank()) {
                    return s;
                }
            }
        } catch (Exception ignored) {
            // Not in a request context (e.g. tests) — fall through
        }

        String mdcValue = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (mdcValue != null && !mdcValue.isBlank()) {
            return mdcValue;
        }

        return UUID.randomUUID().toString();
    }
}
