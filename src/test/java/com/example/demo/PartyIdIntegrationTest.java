package com.example.demo;

import com.example.demo.dto.PartyRequest;
import com.example.demo.dto.PartyResponse;
import com.example.demo.repository.PartyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests against a locally running MongoDB on 127.0.0.1:27017.
 * Start MongoDB before running: mongod --dbpath <path>
 *
 * Validates Requirements 2.1–2.4, 3.1–3.7, 5.1–5.4, 9.3, 9.4.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.data.mongodb.uri=mongodb://mongoadmin:secret@localhost:27017/partydb_test?authSource=admin",
                "app.segment.size=100",
                "app.segment.backoff-initial-ms=100",
                "app.segment.max-retries=2",
                "app.rate-limit.requests-per-second=1000",
                "app.rate-limit.requests-per-minute=10000",
                "app.audit.enabled=false"
        }
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class PartyIdIntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    PartyRepository partyRepository;

    private RestClient restClient;
    private String baseUrl;

    @BeforeEach
    void setUp() {
        baseUrl = "http://localhost:" + port + "/api/v1/parties";
        restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultStatusHandler(status -> true, (req, resp) -> { })
                .build();
        // Clean slate before each test
        partyRepository.deleteAll();
    }

    // -------------------------------------------------------------------------
    // Happy path
    // -------------------------------------------------------------------------
    @Test
    void happyPath_returnsValidTenDigitPartyId() {
        ResponseEntity<PartyResponse> response = post("SRC-001", "SYSTEM-A", "INDIVIDUAL");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String partyId = response.getBody().getPartyId();
        assertThat(partyId).isNotNull().hasSize(10).matches("\\d{10}").startsWith("0");
    }

    @Test
    void happyPath_organisationPartyId_startsWithNine() {
        ResponseEntity<PartyResponse> response = post("ORG-001", "SYSTEM-B", "ORGANISATION");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String partyId = response.getBody().getPartyId();
        assertThat(partyId).hasSize(10).matches("\\d{10}").startsWith("9");
    }

    @Test
    void happyPath_responseContainsCorrelationIdAndGeneratedAt() {
        ResponseEntity<PartyResponse> response = post("SRC-CORR-001", "SYSTEM-A", "INDIVIDUAL");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        PartyResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getCorrelationId()).isNotBlank();
        assertThat(body.getGeneratedAt()).isNotNull();
    }

    // -------------------------------------------------------------------------
    // Idempotency
    // -------------------------------------------------------------------------
    @Test
    void idempotency_sameBodyReturnsSamePartyId() {
        ResponseEntity<PartyResponse> first  = post("SRC-IDEM-001", "SYSTEM-A", "INDIVIDUAL");
        ResponseEntity<PartyResponse> second = post("SRC-IDEM-001", "SYSTEM-A", "INDIVIDUAL");

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody().getPartyId()).isEqualTo(second.getBody().getPartyId());
        assertThat(partyRepository.count()).isEqualTo(1L);
    }

    @Test
    void idempotency_multipleCallsSameBody_singleRecord() {
        Set<String> partyIds = ConcurrentHashMap.newKeySet();
        for (int i = 0; i < 5; i++) {
            ResponseEntity<PartyResponse> resp = post("SRC-IDEM-002", "SYSTEM-A", "INDIVIDUAL");
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            partyIds.add(resp.getBody().getPartyId());
        }
        assertThat(partyIds).hasSize(1);
        assertThat(partyRepository.count()).isEqualTo(1L);
    }

    // -------------------------------------------------------------------------
    // Concurrency
    // -------------------------------------------------------------------------
    @Test
    void concurrentRequests_sameBody_allReceiveSamePartyId() throws Exception {
        int threadCount = 20;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            futures.add(executor.submit(() -> {
                RestClient client = RestClient.builder()
                        .baseUrl(baseUrl)
                        .defaultStatusHandler(status -> true, (req, resp) -> { })
                        .build();
                startLatch.await();
                ResponseEntity<PartyResponse> resp = client.post()
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(new PartyRequest("SRC-CONC-001", "SYSTEM-CONC", "INDIVIDUAL"))
                        .retrieve()
                        .toEntity(PartyResponse.class);
                assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
                return resp.getBody().getPartyId();
            }));
        }

        startLatch.countDown();
        executor.shutdown();
        executor.awaitTermination(30, TimeUnit.SECONDS);

        Set<String> distinctIds = ConcurrentHashMap.newKeySet();
        for (Future<String> f : futures) {
            distinctIds.add(f.get());
        }

        assertThat(distinctIds).hasSize(1);
        assertThat(partyRepository.count()).isEqualTo(1L);
    }

    // -------------------------------------------------------------------------
    // Validation — 400 responses
    // -------------------------------------------------------------------------
    @Test
    void validation_missingSourceIdentifierId_returns400() {
        assertBadRequest(null, "SYSTEM-A", "INDIVIDUAL");
    }

    @Test
    void validation_missingSourceSystem_returns400() {
        assertBadRequest("SRC-001", null, "INDIVIDUAL");
    }

    @Test
    void validation_missingPartyType_returns400() {
        assertBadRequest("SRC-001", "SYSTEM-A", null);
    }

    @Test
    void validation_invalidPartyType_returns400() {
        assertBadRequest("SRC-001", "SYSTEM-A", "UNKNOWN_TYPE");
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private ResponseEntity<PartyResponse> post(String sid, String ss, String pt) {
        return restClient.post()
                .contentType(MediaType.APPLICATION_JSON)
                .body(new PartyRequest(sid, ss, pt))
                .retrieve()
                .toEntity(PartyResponse.class);
    }

    private void assertBadRequest(String sid, String ss, String pt) {
        ResponseEntity<ProblemDetail> response = restClient.post()
                .contentType(MediaType.APPLICATION_JSON)
                .body(new PartyRequest(sid, ss, pt))
                .retrieve()
                .toEntity(ProblemDetail.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatus()).isEqualTo(400);
    }
}
