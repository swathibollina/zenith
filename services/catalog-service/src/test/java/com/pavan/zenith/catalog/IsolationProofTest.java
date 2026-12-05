package com.pavan.zenith.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.pavan.zenith.testing.integration.PostgresIntegrationTest;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

// Proof that the isolation strategy works. Both tests insert a row with the
// SAME primary key and then assert the table holds exactly one row. Without
// the truncate-before-each in PostgresIntegrationTest, whichever test runs
// second dies on a duplicate-key error (and the count would say 2) - the
// infamous "passes alone, fails together" suite. With it, both pass, in any
// order, run after run, even though the container (and its data) survives
// between runs.
class IsolationProofTest extends PostgresIntegrationTest {

  private static final UUID SHARED_ID = UUID.fromString("00000000-0000-7000-8000-000000000001");

  @Autowired private JdbcTemplate jdbc;

  @Test
  void firstInsertOfTheSharedRow() {
    insertSharedRow();
    assertThat(eventCount()).isEqualTo(1);
  }

  @Test
  void secondInsertOfTheVerySameRow() {
    insertSharedRow();
    assertThat(eventCount()).isEqualTo(1);
  }

  private void insertSharedRow() {
    jdbc.update(
        "insert into event (id, title, venue_timezone, starts_at, ends_at, sales_start_at,"
            + " status) values (?, ?, ?, ?, ?, ?, ?)",
        SHARED_ID,
        "Isolation Proof",
        "UTC",
        OffsetDateTime.parse("2027-01-01T10:00:00Z"),
        OffsetDateTime.parse("2027-01-01T12:00:00Z"),
        OffsetDateTime.parse("2026-12-01T00:00:00Z"),
        "DRAFT");
  }

  private Integer eventCount() {
    return jdbc.queryForObject("select count(*) from event", Integer.class);
  }
}
