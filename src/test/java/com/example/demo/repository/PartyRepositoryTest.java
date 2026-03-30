package com.example.demo.repository;

import com.example.demo.model.PartyRecord;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PartyRepositoryTest {

    @Mock MongoDatabase db;
    @Mock MongoCollection<Document> collection;
    @Mock FindIterable<Document> findIterable;

    PartyRepository repository;

    @BeforeEach
    void setUp() {
        when(db.getCollection(anyString())).thenReturn(collection);
        repository = new PartyRepository(db);
    }

    @Test
    void findBySourceSystemIdentifierIdAndSourceSystem_found_returnsRecord() {
        Document doc = new Document("partyId", "0000000001")
                .append("partyType", "INDIVIDUAL")
                .append("sourceSystem", "SYS")
                .append("sourceSystemIdentifierId", "EXT-1")
                .append("createdAt", Instant.now().toString());

        when(collection.find(any(Bson.class))).thenReturn(findIterable);
        when(findIterable.first()).thenReturn(doc);

        Optional<PartyRecord> result = repository.findBySourceSystemIdentifierIdAndSourceSystem("EXT-1", "SYS");

        assertThat(result).isPresent();
        assertThat(result.get().getPartyId()).isEqualTo("0000000001");
        assertThat(result.get().getSourceSystem()).isEqualTo("SYS");
    }

    @Test
    void findBySourceSystemIdentifierIdAndSourceSystem_notFound_returnsEmpty() {
        when(collection.find(any(Bson.class))).thenReturn(findIterable);
        when(findIterable.first()).thenReturn(null);

        Optional<PartyRecord> result = repository.findBySourceSystemIdentifierIdAndSourceSystem("MISSING", "SYS");

        assertThat(result).isEmpty();
    }

    @Test
    void save_insertsDocument() {
        PartyRecord record = new PartyRecord("0000000002", "INDIVIDUAL", "SYS", "EXT-2", Instant.now());
        repository.save(record);
        verify(collection).insertOne(any(Document.class));
    }

    @Test
    void count_delegatesToCollection() {
        when(collection.countDocuments()).thenReturn(42L);
        assertThat(repository.count()).isEqualTo(42L);
    }

    @Test
    void deleteAll_deletesAllDocuments() {
        repository.deleteAll();
        verify(collection).deleteMany(any(Document.class));
    }
}
