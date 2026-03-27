package com.example.demo.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI partyIdOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Party ID Generation API")
                        .description("Generates and manages unique 10-digit Party IDs for banking customers. " +
                                "Supports idempotent registration, concurrent-safe ID generation, and rate limiting per source system.")
                        .version("v1")
                        .contact(new Contact()
                                .name("Banking Platform Team"))
                        .license(new License()
                                .name("Internal Use Only")))
                .servers(List.of(
                        new Server().url("/").description("Current server")
                ));
    }
}
