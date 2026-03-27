package com.example.demo.repository;

import com.example.demo.model.PartyIdCounter;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface PartyIdCounterRepository extends MongoRepository<PartyIdCounter, String> {

    Optional<PartyIdCounter> findByPartyType(String partyType);
}
