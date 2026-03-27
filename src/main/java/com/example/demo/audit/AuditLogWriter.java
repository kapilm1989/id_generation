package com.example.demo.audit;

import com.example.demo.model.AuditEntry;
import com.example.demo.repository.AuditLogRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Writes audit log entries asynchronously to MongoDB.
 * Fire-and-forget: failures are logged and metered but never propagated to the caller.
 * Can be disabled entirely via {@code app.audit.enabled=false}.
 */
@Component
public class AuditLogWriter {

    private static final Logger log = LoggerFactory.getLogger(AuditLogWriter.class);

    private final AuditLogRepository auditLogRepository;
    private final Counter writeFailureCounter;
    private final boolean auditEnabled;

    public AuditLogWriter(AuditLogRepository auditLogRepository,
                          MeterRegistry meterRegistry,
                          @Value("${app.audit.enabled:true}") boolean auditEnabled) {
        this.auditLogRepository = auditLogRepository;
        this.writeFailureCounter = Counter.builder("audit.write.failure")
                .register(meterRegistry);
        this.auditEnabled = auditEnabled;
    }

    /**
     * Persists the audit entry asynchronously.
     * No-ops silently when {@code app.audit.enabled=false}.
     * Runs on the async executor; all exceptions are caught — this method never throws.
     *
     * @param entry the audit entry to persist
     */
    @Async
    public void write(AuditEntry entry) {
        if (!auditEnabled) {
            log.debug("Audit logging is disabled — skipping entry for partyId={}", entry.getPartyId());
            return;
        }
        try {
            auditLogRepository.save(entry);
        } catch (Exception e) {
            log.error("Failed to write audit log entry for partyId={} correlationId={}: {}",
                    entry.getPartyId(), entry.getCorrelationId(), e.getMessage(), e);
            writeFailureCounter.increment();
        }
    }
}
