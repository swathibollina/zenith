package com.pavan.zenith.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.pavan.zenith.testing.integration.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

// Throwaway proof that the integration-test harness is wired end to end:
// extending PostgresIntegrationTest must give us a booted application talking
// to a real Postgres container. Two cheap questions:
//   1. does the database answer at all?
//   2. did Flyway build the schema in that fresh, empty container?
// Real tests arrive in the next pieces; this file only proves the plumbing.
class PostgresWiringTest extends PostgresIntegrationTest {

  @Autowired private JdbcTemplate jdbc;

  @Test
  void theContainerDatabaseAnswers() {
    final Integer one = jdbc.queryForObject("select 1", Integer.class);
    assertThat(one).isEqualTo(1);
  }

  @Test
  void flywayBuiltTheSchemaInTheFreshContainer() {
    // The container starts EMPTY - no tables. If migrations were applied,
    // Flyway ran our db/migration files against it during boot: live proof
    // they work on a truly blank database. Counted as "some succeeded, none
    // failed" rather than an exact number, so this test does not need
    // editing every time the schema grows a migration.
    final Integer applied =
        jdbc.queryForObject(
            "select count(*) from flyway_schema_history where success", Integer.class);
    final Integer failed =
        jdbc.queryForObject(
            "select count(*) from flyway_schema_history where not success", Integer.class);
    assertThat(applied).isGreaterThanOrEqualTo(1);
    assertThat(failed).isZero();
  }
}
