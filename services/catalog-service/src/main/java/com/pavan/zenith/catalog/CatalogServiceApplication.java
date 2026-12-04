package com.pavan.zenith.catalog;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// The front page of the generated API description: title, version and the
// one paragraph a stranger reads first on /swagger-ui.html.
@OpenAPIDefinition(
    info =
        @Info(
            title = "Zenith Catalog API",
            version = "v1",
            description =
                "Live-event catalog: create events, publish them, browse them page by page."
                    + " Every error is application/problem+json with a stable `code` field"
                    + " and a `traceId` (see docs/error-codes.md in the repository)."))
@SpringBootApplication
public class CatalogServiceApplication {

  public static void main(final String[] args) {
    SpringApplication.run(CatalogServiceApplication.class, args);
  }
}
