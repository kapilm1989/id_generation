package com.example.demo.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Request body for Party ID registration.
 * Implements Requirements 3.1, 3.3–3.6.
 */
@Schema(description = "Request to register a party and obtain a unique Party ID")
public class PartyRequest {

    @Schema(description = "The identifier used by the source system to refer to this party",
            example = "CUST-98765", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "sourceIdentifierId must not be blank")
    private String sourceIdentifierId;

    @Schema(description = "Name of the external system submitting the registration",
            example = "CORE_BANKING", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "sourceSystem must not be blank")
    private String sourceSystem;

    @Schema(description = "Type of party — must be INDIVIDUAL or ORGANISATION",
            example = "INDIVIDUAL", allowableValues = {"INDIVIDUAL", "ORGANISATION"},
            requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "partyType must not be null")
    @Pattern(regexp = "INDIVIDUAL|ORGANISATION", message = "partyType must be INDIVIDUAL or ORGANISATION")
    private String partyType;

    public PartyRequest() {}

    public PartyRequest(String sourceIdentifierId, String sourceSystem, String partyType) {
        this.sourceIdentifierId = sourceIdentifierId;
        this.sourceSystem = sourceSystem;
        this.partyType = partyType;
    }

    public String getSourceIdentifierId() { return sourceIdentifierId; }
    public void setSourceIdentifierId(String sourceIdentifierId) { this.sourceIdentifierId = sourceIdentifierId; }

    public String getSourceSystem() { return sourceSystem; }
    public void setSourceSystem(String sourceSystem) { this.sourceSystem = sourceSystem; }

    public String getPartyType() { return partyType; }
    public void setPartyType(String partyType) { this.partyType = partyType; }
}
