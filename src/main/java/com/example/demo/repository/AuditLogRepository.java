package com.example.demo.repository;

import com.example.demo.model.AuditEntry;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface AuditLogRepository extends MongoRepository<AuditEntry, String> {
    // Append-only: only the inherited save() method is used.
    // No custom query, update, or delete methods are exposed.
}
