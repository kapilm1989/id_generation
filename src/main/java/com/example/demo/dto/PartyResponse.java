package com.example.demo.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * Response body containing the assigned Party ID.
 * Implements Requirement 3.2.
 */
@Schema(description = "Response containing the assigned Party ID")
public class PartyResponse {

    @Schema(description = "10-digit numeric Party ID. Starts with 0 for INDIVIDUAL, 9 for ORGANISATION.",
            example = "0000012345")
    private final String partyId;

    @Schema(description = "Correlation ID echoed from the X-Correlation-Id request header, or a generated UUID if none was supplied.",
            example = "550e8400-e29b-41d4-a716-446655440000")
    private final String correlationId;

    @Schema(description = "UTC timestamp at which this response was generated.",
            example = "2025-03-26T10:15:30.123456Z")
    private final Instant generatedAt;

    @JsonCreator
    public PartyResponse(
            @JsonProperty("partyId")       String partyId,
            @JsonProperty("correlationId") String correlationId,
            @JsonProperty("generatedAt")   Instant generatedAt) {
        this.partyId       = partyId;
        this.correlationId = correlationId;
        this.generatedAt   = generatedAt;
    }

    public String  getPartyId()       { return partyId; }
    public String  getCorrelationId() { return correlationId; }
    public Instant getGeneratedAt()   { return generatedAt; }
}
