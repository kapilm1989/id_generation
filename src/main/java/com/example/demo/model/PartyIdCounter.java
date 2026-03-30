package com.example.demo.model;

/**
 * DTO representing a per-partyType sequence counter in the party_id_counters collection.
 */
public class PartyIdCounter {

    private String id;
    private String partyType;
    private long currentValue;

    public PartyIdCounter() {}

    public PartyIdCounter(String partyType, long currentValue) {
        this.partyType = partyType;
        this.currentValue = currentValue;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getPartyType() { return partyType; }
    public void setPartyType(String partyType) { this.partyType = partyType; }

    public long getCurrentValue() { return currentValue; }
    public void setCurrentValue(long currentValue) { this.currentValue = currentValue; }
}
