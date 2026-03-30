package com.example.demo.generator;

import com.example.demo.config.SegmentConfig;
import com.mongodb.client.MongoDatabase;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class SegmentedIdGeneratorFactory {

    private static final String[] PARTY_TYPES = {"INDIVIDUAL", "ORGANISATION"};

    private final SegmentConfig segmentConfig;
    private final MongoDatabase mongoDatabase;
    private final Map<String, SegmentedIdGenerator> generators = new ConcurrentHashMap<>();

    public SegmentedIdGeneratorFactory(SegmentConfig segmentConfig, MongoDatabase mongoDatabase) {
        this.segmentConfig = segmentConfig;
        this.mongoDatabase = mongoDatabase;
    }

    @PostConstruct
    public void init() {
        for (String partyType : PARTY_TYPES) {
            SegmentedIdGenerator generator = new SegmentedIdGenerator(
                    partyType,
                    segmentConfig.getSize(),
                    segmentConfig.getPrefetchThreshold(),
                    segmentConfig.getMaxRetries(),
                    segmentConfig.getBackoffInitialMs(),
                    mongoDatabase
            );
            generator.init();
            generators.put(partyType, generator);
        }
    }

    public SegmentedIdGenerator getGenerator(String partyType) {
        SegmentedIdGenerator generator = generators.get(partyType);
        if (generator == null) {
            throw new IllegalArgumentException("No generator registered for partyType: " + partyType);
        }
        return generator;
    }
}
