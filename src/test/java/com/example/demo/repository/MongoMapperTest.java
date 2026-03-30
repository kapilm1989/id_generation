package com.example.demo.repository;

import com.example.demo.model.AuditEntry;
import com.example.demo.model.PartyIdCounter;
import com.example.demo.model.PartyRecord;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class MongoMapperTest {

    // -------------------------------------------------------------------------
    // PartyRecord round-trip
    // -------------------------------------------------------------------------

    @Test
    void toDocument_partyRecord_mapsAllFields() {
        PartyRecord r = new PartyRecord("0000000001", "INDIVIDUAL", "SYS", "EXT-1", Instant.parse("2025-01-01T00:00:00Z"));
        Document doc = MongoMapper.toDocument(r);

        assertThat(doc.getString("partyId")).isEqualTo("0000000001");
        assertThat(doc.getString("partyType")).isEqualTo("INDIVIDUAL");
        assertThat(doc.getString("sourceSystem")).isEqualTo("SYS");
        assertThat(doc.getString("sourceSystemIdentifierId")).isEqualTo("EXT-1");
        assertThat(doc.getString("createdAt")).isEqualTo("2025-01-01T00:00:00Z");
    }

    @Test
    void toPartyRecord_fromDocument_mapsAllFields() {
        ObjectId oid = new ObjectId();
        Document doc = new Document("_id", oid)
                .append("partyId", "9000000001")
                .append("partyType", "ORGANISATION")
                .append("sourceSystem", "CRM")
                .append("sourceSystemIdentifierId", "ORG-99")
                .append("createdAt", "2025-06-15T12:00:00Z");

        PartyRecord r = MongoMapper.toPartyRecord(doc);

        assertThat(r.getId()).isEqualTo(oid.toHexString());
        assertThat(r.getPartyId()).isEqualTo("9000000001");
        assertThat(r.getPartyType()).isEqualTo("ORGANISATION");
        assertThat(r.getSourceSystem()).isEqualTo("CRM");
        assertThat(r.getSourceSystemIdentifierId()).isEqualTo("ORG-99");
        assertThat(r.getCreatedAt()).isEqualTo(Instant.parse("2025-06-15T12:00:00Z"));
    }

    @Test
    void toPartyRecord_nullDocument_returnsNull() {
        assertThat(MongoMapper.toPartyRecord(null)).isNull();
    }

    @Test
    void toPartyRecord_missingCreatedAt_doesNotThrow() {
        Document doc = new Document("partyId", "0000000002").append("partyType", "INDIVIDUAL");
        PartyRecord r = MongoMapper.toPartyRecord(doc);
        assertThat(r.getCreatedAt()).isNull();
    }

    // -------------------------------------------------------------------------
    // PartyIdCounter
    // -------------------------------------------------------------------------

    @Test
    void toPartyIdCounter_fromDocument_mapsFields() {
        Document doc = new Document("partyType", "INDIVIDUAL").append("currentValue", 5000L);
        PartyIdCounter c = MongoMapper.toPartyIdCounter(doc);

        assertThat(c.getPartyType()).isEqualTo("INDIVIDUAL");
        assertThat(c.getCurrentValue()).isEqualTo(5000L);
    }

    @Test
    void toPartyIdCounter_intValue_convertsToLong() {
        Document doc = new Document("partyType", "ORGANISATION").append("currentValue", 42);
        PartyIdCounter c = MongoMapper.toPartyIdCounter(doc);
        assertThat(c.getCurrentValue()).isEqualTo(42L);
    }

    @Test
    void toPartyIdCounter_nullDocument_returnsNull() {
        assertThat(MongoMapper.toPartyIdCounter(null)).isNull();
    }

    // -------------------------------------------------------------------------
    // AuditEntry
    // -------------------------------------------------------------------------

    @Test
    void toDocument_auditEntry_mapsAllFields() {
        AuditEntry e = new AuditEntry(
                "0000000001", "INDIVIDUAL", "SYS", "EXT-1",
                Instant.parse("2025-03-01T10:00:00Z"), "corr-123", AuditEntry.Outcome.CREATED);

        Document doc = MongoMapper.toDocument(e);

        assertThat(doc.getString("partyId")).isEqualTo("0000000001");
        assertThat(doc.getString("partyType")).isEqualTo("INDIVIDUAL");
        assertThat(doc.getString("sourceSystem")).isEqualTo("SYS");
        assertThat(doc.getString("sourceSystemIdentifierId")).isEqualTo("EXT-1");
        assertThat(doc.getString("timestamp")).isEqualTo("2025-03-01T10:00:00Z");
        assertThat(doc.getString("correlationId")).isEqualTo("corr-123");
        assertThat(doc.getString("outcome")).isEqualTo("CREATED");
    }

    @Test
    void toDocument_auditEntry_existingReturned_outcomeIsCorrect() {
        AuditEntry e = new AuditEntry(
                "0000000002", "INDIVIDUAL", "SYS", "EXT-2",
                Instant.now(), "corr-456", AuditEntry.Outcome.EXISTING_RETURNED);
        Document doc = MongoMapper.toDocument(e);
        assertThat(doc.getString("outcome")).isEqualTo("EXISTING_RETURNED");
    }
}
