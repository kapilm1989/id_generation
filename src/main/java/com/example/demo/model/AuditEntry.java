package com.example.demo.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Document("party_audit_log")
public class AuditEntry {

    public enum Outcome {
        CREATED,
        EXISTING_RETURNED
    }

    @Id
    private String id;

    private String partyId;
    private String partyType;
    private String sourceSystem;
    private String sourceSystemIdentifierId;
    private Instant timestamp;
    private String correlationId;
    private Outcome outcome;

    public AuditEntry() {}

    public AuditEntry(String partyId, String partyType, String sourceSystem,
                      String sourceSystemIdentifierId, Instant timestamp,
                      String correlationId, Outcome outcome) {
        this.partyId = partyId;
        this.partyType = partyType;
        this.sourceSystem = sourceSystem;
        this.sourceSystemIdentifierId = sourceSystemIdentifierId;
        this.timestamp = timestamp;
        this.correlationId = correlationId;
        this.outcome = outcome;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getPartyId() { return partyId; }
    public void setPartyId(String partyId) { this.partyId = partyId; }

    public String getPartyType() { return partyType; }
    public void setPartyType(String partyType) { this.partyType = partyType; }

    public String getSourceSystem() { return sourceSystem; }
    public void setSourceSystem(String sourceSystem) { this.sourceSystem = sourceSystem; }

    public String getSourceSystemIdentifierId() { return sourceSystemIdentifierId; }
    public void setSourceSystemIdentifierId(String sourceSystemIdentifierId) {
        this.sourceSystemIdentifierId = sourceSystemIdentifierId;
    }

    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }

    public String getCorrelationId() { return correlationId; }
    public void setCorrelationId(String correlationId) { this.correlationId = correlationId; }

    public Outcome getOutcome() { return outcome; }
    public void setOutcome(Outcome outcome) { this.outcome = outcome; }
}
