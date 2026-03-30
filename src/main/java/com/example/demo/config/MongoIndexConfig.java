package com.example.demo.config;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import org.bson.Document;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

/**
 * Creates MongoDB indexes using the raw driver on application startup.
 * Replaces the Spring Data MongoDB index resolver approach.
 */
@Configuration
public class MongoIndexConfig {

    private final MongoDatabase mongoDatabase;

    public MongoIndexConfig(MongoDatabase mongoDatabase) {
        this.mongoDatabase = mongoDatabase;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initIndexes() {
        // party_registry: unique compound index on (sourceSystemIdentifierId, sourceSystem)
        MongoCollection<Document> partyRegistry = mongoDatabase.getCollection("party_registry");
        partyRegistry.createIndex(
                Indexes.compoundIndex(
                        Indexes.ascending("sourceSystemIdentifierId"),
                        Indexes.ascending("sourceSystem")
                ),
                new IndexOptions().unique(true)
        );
        // party_registry: unique index on partyId
        partyRegistry.createIndex(
                Indexes.ascending("partyId"),
                new IndexOptions().unique(true)
        );

        // party_id_counters: unique index on partyType
        MongoCollection<Document> counters = mongoDatabase.getCollection("party_id_counters");
        counters.createIndex(
                Indexes.ascending("partyType"),
                new IndexOptions().unique(true)
        );
    }
}
