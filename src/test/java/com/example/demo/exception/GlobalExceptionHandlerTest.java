package com.example.demo.exception;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for GlobalExceptionHandler.
 * Validates: Requirements 3.3–3.7
 */
class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler handler;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
    }

    // --- Requirement 3.3: Validation errors → 400 ---

    @Test
    void handleValidation_returns400WithFieldErrors() {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "request");
        bindingResult.addError(new FieldError("request", "partyType", "must not be blank"));
        bindingResult.addError(new FieldError("request", "sourceSystem", "must not be null"));

        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, bindingResult);

        ResponseEntity<ProblemDetail> response = handler.handleValidation(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(400);
        assertThat(body.getDetail()).contains("must not be blank");
        assertThat(body.getDetail()).contains("must not be null");

        @SuppressWarnings("unchecked")
        List<String> errors = (List<String>) body.getProperties().get("errors");
        assertThat(errors).containsExactlyInAnyOrder("must not be blank", "must not be null");
    }

    @Test
    void handleValidation_singleFieldError_detailContainsMessage() {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "request");
        bindingResult.addError(new FieldError("request", "partyType", "size must be between 1 and 50"));

        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, bindingResult);

        ResponseEntity<ProblemDetail> response = handler.handleValidation(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().getDetail()).contains("size must be between 1 and 50");
    }

    // --- Requirement 3.5: ServiceUnavailableException → 503 ---

    @Test
    void handleServiceUnavailable_returns503WithRetryableFlag() {
        ServiceUnavailableException ex = new ServiceUnavailableException("ID generator is temporarily unavailable");

        ResponseEntity<ProblemDetail> response = handler.handleServiceUnavailable(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(503);
        assertThat(body.getDetail()).isEqualTo("ID generator is temporarily unavailable");
        assertThat(body.getProperties()).containsEntry("retryable", true);
    }

    @Test
    void handleServiceUnavailable_preservesExceptionMessage() {
        String message = "MongoDB segment counter unavailable";
        ServiceUnavailableException ex = new ServiceUnavailableException(message);

        ResponseEntity<ProblemDetail> response = handler.handleServiceUnavailable(ex);

        assertThat(response.getBody().getDetail()).isEqualTo(message);
    }

    // --- Requirement 3.6: TooManyRequestsException → 429 with Retry-After ---

    @Test
    void handleTooManyRequests_returns429WithRetryAfterHeader() {
        TooManyRequestsException ex = new TooManyRequestsException("Rate limit exceeded");

        ResponseEntity<ProblemDetail> response = handler.handleTooManyRequests(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(429);
        assertThat(body.getDetail()).isEqualTo("Rate limit exceeded");
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
    }

    @Test
    void handleTooManyRequests_preservesExceptionMessage() {
        String message = "Too many requests from this client";
        TooManyRequestsException ex = new TooManyRequestsException(message);

        ResponseEntity<ProblemDetail> response = handler.handleTooManyRequests(ex);

        assertThat(response.getBody().getDetail()).isEqualTo(message);
    }

    // --- Requirement 3.7: Generic Exception → 500 with non-sensitive message ---

    @Test
    void handleGeneral_returns500WithNonSensitiveMessage() {
        Exception ex = new RuntimeException("NullPointerException: secret internal detail");

        ResponseEntity<ProblemDetail> response = handler.handleGeneral(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(500);
        // Must NOT leak the original exception message
        assertThat(body.getDetail()).doesNotContain("NullPointerException");
        assertThat(body.getDetail()).doesNotContain("secret internal detail");
        assertThat(body.getDetail()).isEqualTo("An internal error occurred");
    }

    @Test
    void handleGeneral_checkedExceptionAlsoReturns500() {
        Exception ex = new Exception("checked exception detail");

        ResponseEntity<ProblemDetail> response = handler.handleGeneral(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().getDetail()).isEqualTo("An internal error occurred");
    }
}
