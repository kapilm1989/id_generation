package com.example.demo.audit;

import com.example.demo.model.AuditEntry;
import com.example.demo.repository.AuditLogRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for AuditLogWriter failure isolation.
 * Validates: Requirements 13.6
 *
 * Note: @Async is a Spring proxy concern. Invoking write() directly on a plain
 * instance bypasses the proxy, so the method runs synchronously — ideal for
 * unit testing the exception-isolation logic without a Spring context.
 */
@ExtendWith(MockitoExtension.class)
class AuditLogWriterTest {

    @Mock
    private AuditLogRepository auditLogRepository;

    private MeterRegistry meterRegistry;
    private AuditLogWriter auditLogWriter;

    @BeforeEach
    void setUp() {
        // Use a real SimpleMeterRegistry so we can assert counter increments
        meterRegistry = new SimpleMeterRegistry();
        auditLogWriter = new AuditLogWriter(auditLogRepository, meterRegistry, true);
    }

    private AuditEntry sampleEntry() {
        return new AuditEntry(
                "PARTY-001", "INDIVIDUAL", "SYS-A", "EXT-123",
                Instant.now(), "corr-xyz", AuditEntry.Outcome.CREATED
        );
    }

    @Test
    void write_doesNotPropagateException_whenRepositoryThrows() {
        // Arrange
        doThrow(new RuntimeException("Mongo unavailable"))
                .when(auditLogRepository).save(any());

        // Act & Assert — must not throw
        assertThatCode(() -> auditLogWriter.write(sampleEntry()))
                .doesNotThrowAnyException();
    }

    @Test
    void write_incrementsFailureCounter_whenRepositoryThrows() {
        // Arrange
        doThrow(new RuntimeException("Mongo unavailable"))
                .when(auditLogRepository).save(any());

        // Act
        auditLogWriter.write(sampleEntry());

        // Assert
        Counter counter = meterRegistry.find("audit.write.failure").counter();
        assertThatCode(() -> {
            assert counter != null : "audit.write.failure counter should be registered";
            assert counter.count() == 1.0 : "Failure counter should be incremented once";
        }).doesNotThrowAnyException();
    }

    @Test
    void write_doesNotThrow_whenRepositorySucceeds() {
        // Arrange — save() returns normally (default mock behaviour)

        // Act & Assert
        assertThatCode(() -> auditLogWriter.write(sampleEntry()))
                .doesNotThrowAnyException();

        verify(auditLogRepository).save(any(AuditEntry.class));
    }

    @Test
    void write_skipsRepository_whenAuditDisabled() {
        AuditLogWriter disabled = new AuditLogWriter(auditLogRepository, meterRegistry, false);

        assertThatCode(() -> disabled.write(sampleEntry()))
                .doesNotThrowAnyException();

        verifyNoInteractions(auditLogRepository);
    }
}
