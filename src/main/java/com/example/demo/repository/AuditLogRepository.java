package com.example.demo.repository;

import com.example.demo.model.AuditEntry;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import org.bson.Document;
import org.springframework.stereotype.Repository;

/**
 * Raw-driver append-only repository for the party_audit_log collection.
 */
@Repository
public class AuditLogRepository {

    private final MongoCollection<Document> collection;

    public AuditLogRepository(MongoDatabase db) {
        this.collection = db.getCollection("party_audit_log");
    }

    /** Appends a new audit entry. Never updates or deletes. */
    public void save(AuditEntry entry) {
        collection.insertOne(MongoMapper.toDocument(entry));
    }

    /** For test verification only. */
    public long countBySourceSystemIdentifierId(String sourceSystemIdentifierId) {
        return collection.countDocuments(
                Filters.eq("sourceSystemIdentifierId", sourceSystemIdentifierId));
    }
}
