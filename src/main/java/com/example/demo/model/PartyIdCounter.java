package com.example.demo.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("party_id_counters")
public class PartyIdCounter {

    @Id
    private String id;

    @Indexed(unique = true)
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
