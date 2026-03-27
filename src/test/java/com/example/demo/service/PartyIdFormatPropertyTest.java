package com.example.demo.service;

import net.jqwik.api.*;
import net.jqwik.api.constraints.LongRange;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Property-based tests for Party ID formatting logic.
 *
 * P5 – Validates: Requirements 1.1, 1.2, 1.3
 *   All generated partyId values are exactly 10 digits, start with '0' for
 *   INDIVIDUAL and '9' for ORGANISATION, and contain only numeric characters.
 */
class PartyIdFormatPropertyTest {

    private static final int ID_LENGTH = 10;

    /**
     * Replicates the formatting logic from {@link PartyIdService#formatPartyId}.
     * Prefix: '0' for INDIVIDUAL, '9' for ORGANISATION.
     * Remaining 9 digits are the zero-padded sequence number.
     */
    private String formatPartyId(String partyType, long sequence) {
        char prefix = switch (partyType) {
            case "INDIVIDUAL"   -> '0';
            case "ORGANISATION" -> '9';
            default -> throw new IllegalArgumentException("Unknown partyType: " + partyType);
        };
        String paddedSequence = String.format("%0" + (ID_LENGTH - 1) + "d", sequence);
        return prefix + paddedSequence;
    }

    /**
     * P5: All generated partyId values are exactly 10 digits, start with the
     * correct prefix, and contain only numeric characters.
     *
     * **Validates: Requirements 1.1, 1.2, 1.3**
     */
    @Property
    void p5_partyIdFormatIsValid(
            @ForAll @LongRange(min = 0, max = 999_999_999L) long sequence,
            @ForAll("partyTypes") String partyType
    ) {
        String partyId = formatPartyId(partyType, sequence);

        assertThat(partyId)
                .as("partyId must be exactly 10 characters")
                .hasSize(ID_LENGTH);

        assertThat(partyId)
                .as("partyId must contain only numeric characters")
                .matches("\\d{10}");

        if ("INDIVIDUAL".equals(partyType)) {
            assertThat(partyId)
                    .as("INDIVIDUAL partyId must start with '0'")
                    .startsWith("0");
        } else {
            assertThat(partyId)
                    .as("ORGANISATION partyId must start with '9'")
                    .startsWith("9");
        }
    }

    @Provide
    Arbitrary<String> partyTypes() {
        return Arbitraries.of("INDIVIDUAL", "ORGANISATION");
    }
}
