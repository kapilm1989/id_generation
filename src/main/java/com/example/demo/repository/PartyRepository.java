package com.example.demo.repository;

import com.example.demo.model.PartyRecord;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import org.bson.Document;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Raw-driver repository for the party_registry collection.
 */
@Repository
public class PartyRepository {

    private final MongoCollection<Document> collection;

    public PartyRepository(MongoDatabase db) {
        this.collection = db.getCollection("party_registry");
    }

    public Optional<PartyRecord> findBySourceSystemIdentifierIdAndSourceSystem(
            String sourceSystemIdentifierId, String sourceSystem) {
        Document doc = collection.find(
                Filters.and(
                        Filters.eq("sourceSystemIdentifierId", sourceSystemIdentifierId),
                        Filters.eq("sourceSystem", sourceSystem)
                )
        ).first();
        return Optional.ofNullable(MongoMapper.toPartyRecord(doc));
    }

    public void save(PartyRecord record) {
        collection.insertOne(MongoMapper.toDocument(record));
    }

    public long count() {
        return collection.countDocuments();
    }

    public void deleteAll() {
        collection.deleteMany(new Document());
    }

    MongoCollection<Document> raw() {
        return collection;
    }
}
