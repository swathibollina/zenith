package com.pavan.zenith.identity;

import com.pavan.zenith.identity.config.PasswordConfig;
import com.pavan.zenith.testing.integration.PostgresIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

// ============================================================================
// BASE CLASS FOR IDENTITY TESTS THAT LOG IN (Task 2.1, Step 9).
//
// The login reads the DATABASE now, and PostgresIntegrationTest empties
// every table before every test - so each test must start by putting the
// demo user back. JUnit runs a parent's @BeforeEach before the child's, so
// the order is always: wipe (parent), seed (here), then the test.
//
// The rows mirror the local-profile seed: demo wears the USER hat in the
// Local Dev Organization, allowed events:read and orders:write. Tests that
// assert token claims rely on exactly these values.
//
// The hash is computed ONCE per test run (static field) with the service's
// own encoder - Argon2id is deliberately slow, so once is enough.
// ============================================================================
public abstract class IdentityIntegrationTestBase extends PostgresIntegrationTest {

  private static final String DEMO_HASH =
      new PasswordConfig().passwordEncoder().encode("demo-dev-password");

  @Autowired protected JdbcTemplate jdbc;

  @BeforeEach
  void seedDemoUser() {
    jdbc.update(
        "insert into identity.organizations (id, name) "
            + "values ('11111111-1111-1111-1111-111111111111', 'Local Dev Organization')");
    jdbc.update(
        "insert into identity.users (id, username, password_hash) "
            + "values ('22222222-2222-2222-2222-222222222202', 'demo', ?)",
        DEMO_HASH);
    jdbc.update(
        "insert into identity.roles (id, name) "
            + "values ('33333333-3333-3333-3333-333333333302', 'USER')");
    jdbc.update(
        "insert into identity.permissions (id, name) values "
            + "('44444444-4444-4444-4444-444444444401', 'events:read'), "
            + "('44444444-4444-4444-4444-444444444402', 'orders:write')");
    jdbc.update(
        "insert into identity.role_permissions (role_id, permission_id) values "
            + "('33333333-3333-3333-3333-333333333302', '44444444-4444-4444-4444-444444444401'), "
            + "('33333333-3333-3333-3333-333333333302', '44444444-4444-4444-4444-444444444402')");
    jdbc.update(
        "insert into identity.memberships (user_id, organization_id, role_id) "
            + "values ('22222222-2222-2222-2222-222222222202', "
            + "'11111111-1111-1111-1111-111111111111', "
            + "'33333333-3333-3333-3333-333333333302')");
  }
}
