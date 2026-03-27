package com.example.demo.controller;

import com.example.demo.dto.PartyRequest;
import com.example.demo.dto.PartyResponse;
import com.example.demo.exception.ServiceUnavailableException;
import com.example.demo.generator.SegmentedIdGeneratorFactory;
import com.example.demo.service.PartyIdService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * REST controller for Party ID registration.
 * Implements Requirements 3.1, 3.2, 9.5, 10.5.
 */
@Tag(name = "Party IDs", description = "Register parties and retrieve their unique 10-digit Party IDs")
@RestController
@RequestMapping("/api/v1/parties")
public class PartyIdController {

    private final PartyIdService partyIdService;
    private final SegmentedIdGeneratorFactory generatorFactory;

    public PartyIdController(PartyIdService partyIdService,
                             SegmentedIdGeneratorFactory generatorFactory) {
        this.partyIdService = partyIdService;
        this.generatorFactory = generatorFactory;
    }

    /**
     * Registers a party and returns its assigned Party ID.
     *
     * <p>Returns 503 if either generator is not yet ready (startup or MongoDB outage).
     * Returns 200 with the partyId on success.
     */
    @Operation(
            summary = "Register a party and get its Party ID",
            description = "Idempotent: submitting the same sourceIdentifierId + sourceSystem always returns the same partyId. " +
                    "Individual IDs start with 0, Organisation IDs start with 9. All IDs are exactly 10 digits."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Party ID returned (new or existing)",
                    content = @Content(schema = @Schema(implementation = PartyResponse.class))),
            @ApiResponse(responseCode = "400", description = "Validation error — missing or invalid fields",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Rate limit exceeded for this sourceSystem",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "503", description = "Service unavailable — generator initialising or MongoDB unreachable",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping
    public ResponseEntity<PartyResponse> createParty(@Valid @RequestBody PartyRequest request) {
        if (!generatorFactory.getGenerator("INDIVIDUAL").isReady()
                || !generatorFactory.getGenerator("ORGANISATION").isReady()) {
            throw new ServiceUnavailableException("Service is initialising, please retry shortly");
        }

        PartyIdService.PartyResult result = partyIdService.getOrCreate(request);
        return ResponseEntity.ok(
                new PartyResponse(result.partyId(), result.correlationId(), Instant.now())
        );
    }
}
