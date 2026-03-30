package com.example.demo.config;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the raw MongoDB driver client and database beans.
 * Replaces spring-boot-starter-data-mongodb auto-configuration.
 */
@Configuration
public class MongoConfig {

    @Value("${spring.data.mongodb.uri}")
    private String mongoUri;

    @Value("${spring.data.mongodb.database:partydb}")
    private String databaseName;

    @Bean(destroyMethod = "close")
    public MongoClient mongoClient() {
        return MongoClients.create(mongoUri);
    }

    @Bean
    public MongoDatabase mongoDatabase(MongoClient mongoClient) {
        // Extract database name from URI if present (mongodb://.../<dbname>?...)
        String db = extractDatabaseName(mongoUri);
        if (db == null || db.isBlank()) {
            db = databaseName;
        }
        return mongoClient.getDatabase(db);
    }

    private String extractDatabaseName(String uri) {
        try {
            // URI format: mongodb://[user:pass@]host[:port]/dbname[?options]
            String path = uri.replaceFirst("mongodb://[^/]*/", "");
            int q = path.indexOf('?');
            String db = q >= 0 ? path.substring(0, q) : path;
            return db.isBlank() ? null : db;
        } catch (Exception e) {
            return null;
        }
    }
}
