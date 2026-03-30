package com.example.demo.repository;

import com.example.demo.model.AuditEntry;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuditLogRepositoryTest {

    @Mock MongoDatabase db;
    @Mock MongoCollection<Document> collection;

    AuditLogRepository repository;

    @BeforeEach
    void setUp() {
        when(db.getCollection(anyString())).thenReturn(collection);
        repository = new AuditLogRepository(db);
    }

    @Test
    void save_insertsDocument() {
        AuditEntry entry = new AuditEntry(
                "0000000001", "INDIVIDUAL", "SYS", "EXT-1",
                Instant.now(), "corr-1", AuditEntry.Outcome.CREATED);

        repository.save(entry);

        verify(collection).insertOne(any(Document.class));
    }

    @Test
    void save_neverUpdatesOrDeletes() {
        AuditEntry entry = new AuditEntry(
                "0000000002", "INDIVIDUAL", "SYS", "EXT-2",
                Instant.now(), "corr-2", AuditEntry.Outcome.EXISTING_RETURNED);

        repository.save(entry);

        verify(collection, never()).updateOne(any(org.bson.conversions.Bson.class), any(org.bson.conversions.Bson.class));
        verify(collection, never()).deleteOne(any());
        verify(collection, never()).deleteMany(any());
    }

    @Test
    void countBySourceSystemIdentifierId_delegatesToCollection() {
        when(collection.countDocuments(any(Bson.class))).thenReturn(3L);
        assertThat(repository.countBySourceSystemIdentifierId("EXT-1")).isEqualTo(3L);
    }
}
