package com.example.demo.config;

import com.example.demo.model.PartyIdCounter;
import com.example.demo.model.PartyRecord;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.CompoundIndexDefinition;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.index.IndexResolver;
import org.springframework.data.mongodb.core.index.MongoPersistentEntityIndexResolver;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;

@Configuration
public class MongoIndexConfig {

    private final MongoTemplate mongoTemplate;
    private final MongoMappingContext mongoMappingContext;

    public MongoIndexConfig(MongoTemplate mongoTemplate, MongoMappingContext mongoMappingContext) {
        this.mongoTemplate = mongoTemplate;
        this.mongoMappingContext = mongoMappingContext;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initIndexes() {
        // Unique compound index on party_registry (sourceSystemIdentifierId, sourceSystem) - Req 4.2, 5.3
        IndexOperations partyOps = mongoTemplate.indexOps(PartyRecord.class);
        partyOps.ensureIndex(
            new CompoundIndexDefinition(
                new org.bson.Document("sourceSystemIdentifierId", 1).append("sourceSystem", 1)
            ).unique()
        );

        // Resolve and apply annotation-driven indexes (e.g. @Indexed(unique=true) on partyId) - Req 4.3
        IndexResolver resolver = new MongoPersistentEntityIndexResolver(mongoMappingContext);
        resolver.resolveIndexFor(PartyRecord.class).forEach(partyOps::ensureIndex);

        // Unique index on party_id_counters.partyType - Req 5.3
        IndexOperations counterOps = mongoTemplate.indexOps(PartyIdCounter.class);
        resolver.resolveIndexFor(PartyIdCounter.class).forEach(counterOps::ensureIndex);
    }
}
