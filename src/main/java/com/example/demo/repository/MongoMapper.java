package com.example.demo.repository;

import com.example.demo.model.AuditEntry;
import com.example.demo.model.PartyIdCounter;
import com.example.demo.model.PartyRecord;
import org.bson.Document;
import org.bson.types.ObjectId;

import java.time.Instant;

/**
 * Converts between BSON {@link Document} and domain DTOs.
 */
public class MongoMapper {

    private MongoMapper() {}

    public static Document toDocument(PartyRecord r) {
        Document doc = new Document()
                .append("partyId",                  r.getPartyId())
                .append("partyType",                r.getPartyType())
                .append("sourceSystem",             r.getSourceSystem())
                .append("sourceSystemIdentifierId", r.getSourceSystemIdentifierId())
                .append("createdAt",                r.getCreatedAt() != null ? r.getCreatedAt().toString() : null);
        if (r.getId() != null) {
            doc.append("_id", new ObjectId(r.getId()));
        }
        return doc;
    }

    public static PartyRecord toPartyRecord(Document doc) {
        if (doc == null) return null;
        PartyRecord r = new PartyRecord();
        r.setId(doc.getObjectId("_id") != null ? doc.getObjectId("_id").toHexString() : null);
        r.setPartyId(doc.getString("partyId"));
        r.setPartyType(doc.getString("partyType"));
        r.setSourceSystem(doc.getString("sourceSystem"));
        r.setSourceSystemIdentifierId(doc.getString("sourceSystemIdentifierId"));
        String createdAt = doc.getString("createdAt");
        if (createdAt != null) r.setCreatedAt(Instant.parse(createdAt));
        return r;
    }

    public static PartyIdCounter toPartyIdCounter(Document doc) {
        if (doc == null) return null;
        PartyIdCounter c = new PartyIdCounter();
        c.setId(doc.getObjectId("_id") != null ? doc.getObjectId("_id").toHexString() : null);
        c.setPartyType(doc.getString("partyType"));
        Object val = doc.get("currentValue");
        if (val instanceof Number n) c.setCurrentValue(n.longValue());
        return c;
    }

    public static Document toDocument(AuditEntry e) {
        return new Document()
                .append("partyId",                  e.getPartyId())
                .append("partyType",                e.getPartyType())
                .append("sourceSystem",             e.getSourceSystem())
                .append("sourceSystemIdentifierId", e.getSourceSystemIdentifierId())
                .append("timestamp",                e.getTimestamp() != null ? e.getTimestamp().toString() : null)
                .append("correlationId",            e.getCorrelationId())
                .append("outcome",                  e.getOutcome() != null ? e.getOutcome().name() : null);
    }
}
