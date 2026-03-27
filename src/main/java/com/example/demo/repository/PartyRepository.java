package com.example.demo.repository;

import com.example.demo.model.PartyRecord;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface PartyRepository extends MongoRepository<PartyRecord, String> {

    Optional<PartyRecord> findBySourceSystemIdentifierIdAndSourceSystem(
            String sourceSystemIdentifierId, String sourceSystem);
}
