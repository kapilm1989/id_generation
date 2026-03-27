package com.example.demo.generator;

import com.example.demo.config.SegmentConfig;
import jakarta.annotation.PostConstruct;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Factory that creates and manages one {@link SegmentedIdGenerator} per PartyType.
 */
@Component
public class SegmentedIdGeneratorFactory {

    private static final String[] PARTY_TYPES = {"INDIVIDUAL", "ORGANISATION"};

    private final SegmentConfig segmentConfig;
    private final MongoTemplate mongoTemplate;

    private final Map<String, SegmentedIdGenerator> generators = new ConcurrentHashMap<>();

    public SegmentedIdGeneratorFactory(SegmentConfig segmentConfig, MongoTemplate mongoTemplate) {
        this.segmentConfig = segmentConfig;
        this.mongoTemplate = mongoTemplate;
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
                    mongoTemplate
            );
            generator.init();
            generators.put(partyType, generator);
        }
    }

    /**
     * Returns the generator for the given partyType.
     *
     * @param partyType "INDIVIDUAL" or "ORGANISATION"
     * @return the corresponding {@link SegmentedIdGenerator}
     * @throws IllegalArgumentException if the partyType is unknown
     */
    public SegmentedIdGenerator getGenerator(String partyType) {
        SegmentedIdGenerator generator = generators.get(partyType);
        if (generator == null) {
            throw new IllegalArgumentException("No generator registered for partyType: " + partyType);
        }
        return generator;
    }
}
