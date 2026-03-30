package com.example.demo.controller;

import com.example.demo.dto.PartyRequest;
import com.example.demo.dto.PartyResponse;
import com.example.demo.exception.ServiceUnavailableException;
import com.example.demo.generator.SegmentedIdGenerator;
import com.example.demo.generator.SegmentedIdGeneratorFactory;
import com.example.demo.service.PartyIdService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PartyIdControllerTest {

    @Mock PartyIdService partyIdService;
    @Mock SegmentedIdGeneratorFactory generatorFactory;
    @Mock SegmentedIdGenerator individualGenerator;
    @Mock SegmentedIdGenerator organisationGenerator;

    PartyIdController controller;

    @BeforeEach
    void setUp() {
        controller = new PartyIdController(partyIdService, generatorFactory);
        when(generatorFactory.getGenerator("INDIVIDUAL")).thenReturn(individualGenerator);
        when(generatorFactory.getGenerator("ORGANISATION")).thenReturn(organisationGenerator);
    }

    @Test
    void createParty_returns200_whenGeneratorsReady() {
        when(individualGenerator.isReady()).thenReturn(true);
        when(organisationGenerator.isReady()).thenReturn(true);
        when(partyIdService.getOrCreate(any()))
                .thenReturn(new PartyIdService.PartyResult("0000000042", "corr-1"));

        ResponseEntity<PartyResponse> response =
                controller.createParty(new PartyRequest("EXT-1", "SYS", "INDIVIDUAL"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().getPartyId()).isEqualTo("0000000042");
        assertThat(response.getBody().getCorrelationId()).isEqualTo("corr-1");
        assertThat(response.getBody().getGeneratedAt()).isNotNull();
    }

    @Test
    void createParty_throws503_whenIndividualGeneratorNotReady() {
        // INDIVIDUAL not ready — controller checks INDIVIDUAL first, so ORGANISATION stub not needed
        when(individualGenerator.isReady()).thenReturn(false);

        assertThatThrownBy(() -> controller.createParty(new PartyRequest("EXT-1", "SYS", "INDIVIDUAL")))
                .isInstanceOf(ServiceUnavailableException.class)
                .hasMessageContaining("initialising");
    }

    @Test
    void createParty_throws503_whenOrganisationGeneratorNotReady() {
        when(individualGenerator.isReady()).thenReturn(true);
        when(organisationGenerator.isReady()).thenReturn(false);

        assertThatThrownBy(() -> controller.createParty(new PartyRequest("EXT-1", "SYS", "ORGANISATION")))
                .isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    void createParty_delegatesToService() {
        when(individualGenerator.isReady()).thenReturn(true);
        when(organisationGenerator.isReady()).thenReturn(true);
        when(partyIdService.getOrCreate(any()))
                .thenReturn(new PartyIdService.PartyResult("9000000001", "corr-2"));

        PartyRequest request = new PartyRequest("ORG-1", "SYS", "ORGANISATION");
        controller.createParty(request);

        verify(partyIdService).getOrCreate(request);
    }
}
