package com.pavan.zenith.testing.integration;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

// ============================================================================
// WHAT THIS CLASS IS
//
// The base class for every integration test in this repository. Extending it
// gives a test three things:
//   1. a REAL Postgres (the postgres:17-alpine Docker image), started by
//      Testcontainers - not H2, not a fake, the actual engine production uses;
//   2. exactly ONE such container for the whole JVM, shared by all tests,
//      and (with reuse enabled on the machine) kept alive BETWEEN runs,
//      so a warm run skips the cold start entirely;
//   3. a booted Spring application (@SpringBootTest) wired to that container,
//      with a clean database before every single test (see ISOLATION below).
//
// THE TRAP THIS SHAPE EXISTS TO DODGE
//
// Testcontainers ships convenient annotations - @Testcontainers on the class,
// @Container on the field - and almost every tutorial uses them. We must NOT:
// they tie the container's life to the TEST CLASS, stopping it when the class
// finishes. That silently defeats withReuse(true): no error, no warning, just
// a fresh container and the full cold start on every run - which is exactly
// how integration suites become so slow nobody runs them. So the container
// here is a plain static field we start ourselves, once, in a static
// initializer. Nothing stops it; reuse can do its job.
//
// REUSE HAS TWO HALVES: withReuse(true) below is only the request. The
// machine must also opt in with a line in ~/.testcontainers.properties
// (testcontainers.reuse.enable=true) - without it every run pays the cold
// start. See docs/local-setup.md.
//
// ISOLATION STRATEGY (a deliberate choice, Task 1.11):
//
// One live database is shared by all tests - and, with reuse, by all RUNS -
// so leftover rows must never leak from one test into another. Two standard
// strategies exist:
//
//   chosen:   TRUNCATE BEFORE EACH TEST (the @BeforeEach below empties every
//             application table). Tests see real commits, exactly like
//             production code does.
//   rejected: TRANSACTIONAL ROLLBACK (@Transactional on the tests; Spring
//             rolls everything back afterwards). Faster per test, but its
//             characteristic failure mode disqualifies it here: anything
//             that COMMITS outside the test's own transaction is not rolled
//             back and leaks. Our golden-path test drives the app through
//             REAL HTTP - the server handles those requests on other threads
//             in its own transactions, which commit no matter what the test
//             transaction does. The suite would LOOK isolated while quietly
//             poisoning later tests. Rollback also hides commit-time
//             behaviour (constraint checks, version bumps becoming visible)
//             - things this project explicitly wants tested.
//
// Truncating BEFORE each test (not after) is also deliberate: an "after"
// cleanup never runs when a test crashes hard, and does nothing about rows
// a PREVIOUS run left in the reused container. "Before" guarantees a clean
// start no matter what history the database carries.
// ============================================================================
// Services that carry platform-security stay UNGUARDED in the ordinary
// integration suites: these tests exercise business behavior, not tokens,
// and forcing a token onto hundreds of existing requests would bury what
// each test is about. Dedicated security suites flip the guard back on by
// registering zenith.security.enabled=true in their own
// @DynamicPropertySource.
//
// WHY the default sits in @TestPropertySource and the override in
// @DynamicPropertySource - and not both in the same place: test properties
// live in LAYERS with a documented ranking, and dynamic properties ALWAYS
// outrank @TestPropertySource ones. Default in the weaker layer, override
// in the stronger layer = the override wins by specification. The first
// two attempts put both writes in the SAME layer (both dynamic), where the
// winner is decided by registration order between a base class and its
// subclass - an order that turned out to vary, silently re-disabling the
// guard a security suite had switched on. Never two writers in one layer.
@TestPropertySource(properties = "zenith.security.enabled=false")
@SpringBootTest
public abstract class PostgresIntegrationTest {

  // One container per JVM: static means "belongs to the class, not to each
  // test object", so every test class extending this shares this single
  // instance. Deliberately no @Container annotation (see header).
  static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:17-alpine").withReuse(true);

  // A static initializer runs ONCE, the first time the JVM loads this class -
  // i.e. when the first integration test starts. If the container is already
  // running from a previous run (reuse), start() finds and adopts it in
  // milliseconds instead of creating a new one.
  static {
    POSTGRES.start();
  }

  // The container's port is chosen by Docker at the moment it starts, so the
  // JDBC URL cannot be written into any config file ahead of time. This
  // Spring hook runs at context-build time and injects the live values,
  // overriding application.yml. The POSTGRES::getJdbcUrl form passes the
  // METHOD itself, read only when Spring needs it.
  @DynamicPropertySource
  static void datasourceProperties(final DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
  }

  @Autowired private DataSource dataSource;

  // The isolation strategy in code: before every test, empty every table the
  // application owns - in EVERY application schema, not just public (each
  // service keeps its tables in its own schema: catalog in public, identity
  // in identity, ...). The table list is read live from Postgres, so new
  // migrations and new schemas are covered automatically; the
  // flyway_schema_history tables are excluded because the schema itself must
  // survive - only DATA is wiped.
  //   truncate          empty the tables (much faster than delete row by row)
  //   restart identity  reset auto-increment counters, if a table ever has one
  //   cascade           let child tables (foreign keys) empty with parents
  // Cost on this suite: a few milliseconds per test. Bought: no test can ever
  // be broken by another test's rows - or by a previous RUN's rows.
  @BeforeEach
  void wipeApplicationTables() throws SQLException {
    try (Connection connection = dataSource.getConnection();
        Statement statement = connection.createStatement()) {
      final List<String> tables = new ArrayList<>();
      try (ResultSet rs =
          statement.executeQuery(
              "select schemaname || '.' || tablename from pg_tables "
                  + "where schemaname not in ('pg_catalog', 'information_schema') "
                  + "and tablename <> 'flyway_schema_history'")) {
        while (rs.next()) {
          tables.add(rs.getString(1));
        }
      }
      if (!tables.isEmpty()) {
        statement.execute(
            "truncate table " + String.join(", ", tables) + " restart identity cascade");
      }
    }
  }
}
