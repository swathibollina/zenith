package com.pavan.zenith.identity;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// Service 2 of 9. The system's ONE authorization server: it checks
// credentials and issues signed tokens (JWTs); every other service only
// verifies them against the public key this service publishes. No business
// data lives here - only users, organizations, roles and permissions.
@OpenAPIDefinition(
    info =
        @Info(
            title = "Zenith Identity API",
            version = "v1",
            description =
                "The platform's authorization server: issues and rotates the signed tokens"
                    + " every other Zenith service verifies. Every error is"
                    + " application/problem+json with a stable `code` field and a `traceId`"
                    + " (see docs/error-codes.md in the repository)."))
@SpringBootApplication
public class IdentityServiceApplication {

  public static void main(final String[] args) {
    SpringApplication.run(IdentityServiceApplication.class, args);
  }
}
