package com.example.demo.model;

import java.time.Instant;

/**
 * DTO representing a registered party in the party_registry collection.
 */
public class PartyRecord {

    private String id;
    private String partyId;
    private String partyType;
    private String sourceSystem;
    private String sourceSystemIdentifierId;
    private Instant createdAt;

    public PartyRecord() {}

    public PartyRecord(String partyId, String partyType, String sourceSystem,
                       String sourceSystemIdentifierId, Instant createdAt) {
        this.partyId = partyId;
        this.partyType = partyType;
        this.sourceSystem = sourceSystem;
        this.sourceSystemIdentifierId = sourceSystemIdentifierId;
        this.createdAt = createdAt;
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
    public void setSourceSystemIdentifierId(String v) { this.sourceSystemIdentifierId = v; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
