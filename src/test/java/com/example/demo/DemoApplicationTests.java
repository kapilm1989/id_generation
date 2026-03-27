package com.example.demo;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Smoke test — verifies the Spring context loads successfully.
 * Requires MongoDB running on localhost:27017 with mongoadmin credentials.
 */
@SpringBootTest(properties = {
        "spring.data.mongodb.uri=mongodb://mongoadmin:secret@localhost:27017/partydb_test?authSource=admin",
        "app.segment.size=10",
        "app.segment.backoff-initial-ms=0",
        "app.segment.max-retries=1",
        "app.audit.enabled=false"
})
class DemoApplicationTests {

    @Test
    void contextLoads() {
    }
}
