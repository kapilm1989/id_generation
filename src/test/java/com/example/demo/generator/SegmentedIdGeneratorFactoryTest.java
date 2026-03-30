package com.example.demo.generator;

import com.example.demo.config.SegmentConfig;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SegmentedIdGeneratorFactoryTest {

    @Mock MongoDatabase mongoDatabase;
    @Mock MongoCollection<Document> collection;

    private SegmentedIdGeneratorFactory buildFactory(int segmentSize) {
        AtomicLong counter = new AtomicLong(0);
        when(mongoDatabase.getCollection(anyString())).thenReturn(collection);
        when(collection.findOneAndUpdate(
                any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenAnswer(inv -> {
                    long v = counter.addAndGet(segmentSize);
                    return new Document("partyType", "X").append("currentValue", v);
                });

        SegmentConfig config = new SegmentConfig();
        config.setSize(segmentSize);
        config.setPrefetchThreshold(0.99); // avoid async prefetch in tests
        config.setMaxRetries(1);
        config.setBackoffInitialMs(0);

        SegmentedIdGeneratorFactory factory = new SegmentedIdGeneratorFactory(config, mongoDatabase);
        factory.init();
        return factory;
    }

    @Test
    void init_createsGeneratorsForBothPartyTypes() {
        SegmentedIdGeneratorFactory factory = buildFactory(100);

        assertThat(factory.getGenerator("INDIVIDUAL")).isNotNull();
        assertThat(factory.getGenerator("ORGANISATION")).isNotNull();
    }

    @Test
    void getGenerator_returnsReadyGenerator() {
        SegmentedIdGeneratorFactory factory = buildFactory(100);

        assertThat(factory.getGenerator("INDIVIDUAL").isReady()).isTrue();
        assertThat(factory.getGenerator("ORGANISATION").isReady()).isTrue();
    }

    @Test
    void getGenerator_unknownPartyType_throwsIllegalArgument() {
        SegmentedIdGeneratorFactory factory = buildFactory(100);

        assertThatThrownBy(() -> factory.getGenerator("UNKNOWN"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("UNKNOWN");
    }

    @Test
    void getGenerator_individualAndOrganisation_areDistinctInstances() {
        SegmentedIdGeneratorFactory factory = buildFactory(100);

        SegmentedIdGenerator ind = factory.getGenerator("INDIVIDUAL");
        SegmentedIdGenerator org = factory.getGenerator("ORGANISATION");

        assertThat(ind).isNotSameAs(org);
    }
}
