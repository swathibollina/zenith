package com.pavan.zenith.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pavan.zenith.testing.integration.PostgresIntegrationTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

// ============================================================================
// THE IDENTITY TABLES (Task 2.1, Step 9).
//
// Four proofs against the real database (Flyway has just run V2 on the
// Testcontainers Postgres):
//
//   1. all seven tables exist in the identity schema;
//   2. they can hold a real little world - an organization, a user, a role
//      with permissions, a membership tying them together, an api key;
//   3. the foreign keys have teeth: a membership pointing at a user that
//      does not exist is refused by the DATABASE itself;
//   4. the seeded local admin is NOT here - these tests run without the
//      "local" profile, exactly like a real environment, so the seed
//      migration must not have run. If someone ever wires the seed into
//      the default migration folder, this test goes red.
// ============================================================================
class IdentitySchemaIntegrationTest extends PostgresIntegrationTest {

  @Autowired private JdbcTemplate jdbc;

  @Test
  void allSevenTablesExist() {
    final List<String> tables =
        jdbc.queryForList(
            "select tablename from pg_tables "
                + "where schemaname = 'identity' and tablename <> 'flyway_schema_history' "
                + "order by tablename",
            String.class);
    assertThat(tables)
        .containsExactly(
            "api_keys",
            "memberships",
            "organizations",
            "permissions",
            "role_permissions",
            "roles",
            "users");
  }

  @Test
  void theTablesCanHoldARealLittleWorld() {
    jdbc.update(
        "insert into identity.organizations (id, name) "
            + "values ('bbbbbbbb-0000-0000-0000-000000000001', 'Fresh Events Ltd')");
    jdbc.update(
        "insert into identity.users (id, username, password_hash) "
            + "values ('aaaaaaaa-0000-0000-0000-000000000001', 'casey', '{argon2}not-a-real-hash')");
    jdbc.update(
        "insert into identity.roles (id, name) "
            + "values ('cccccccc-0000-0000-0000-000000000001', 'ADMIN')");
    jdbc.update(
        "insert into identity.permissions (id, name) "
            + "values ('dddddddd-0000-0000-0000-000000000001', 'events:read')");
    jdbc.update(
        "insert into identity.role_permissions (role_id, permission_id) "
            + "values ('cccccccc-0000-0000-0000-000000000001', "
            + "'dddddddd-0000-0000-0000-000000000001')");
    jdbc.update(
        "insert into identity.memberships (user_id, organization_id, role_id) "
            + "values ('aaaaaaaa-0000-0000-0000-000000000001', "
            + "'bbbbbbbb-0000-0000-0000-000000000001', "
            + "'cccccccc-0000-0000-0000-000000000001')");
    // every column the schema now insists on: partner keys carry a clear
    // lookup prefix, a scope list, and an expiry alongside the hash
    jdbc.update(
        "insert into identity.api_keys "
            + "(id, organization_id, name, key_hash, key_prefix, scopes, expires_at) "
            + "values ('eeeeeeee-0000-0000-0000-000000000001', "
            + "'bbbbbbbb-0000-0000-0000-000000000001', 'partner-feed', "
            + "'not-a-real-hash', 'zk_notreal', 'events:read', now() + interval '30 days')");

    // read the story back through the joins: who belongs where, as what?
    final Map<String, Object> membership =
        jdbc.queryForMap(
            "select u.username, o.name as org, r.name as hat "
                + "from identity.memberships m "
                + "join identity.users u on u.id = m.user_id "
                + "join identity.organizations o on o.id = m.organization_id "
                + "join identity.roles r on r.id = m.role_id");
    assertThat(membership.get("username")).isEqualTo("casey");
    assertThat(membership.get("org")).isEqualTo("Fresh Events Ltd");
    assertThat(membership.get("hat")).isEqualTo("ADMIN");
  }

  @Test
  void foreignKeysRefuseOrphanRows() {
    jdbc.update(
        "insert into identity.organizations (id, name) "
            + "values ('bbbbbbbb-0000-0000-0000-000000000002', 'Lonely Org')");
    jdbc.update(
        "insert into identity.roles (id, name) "
            + "values ('cccccccc-0000-0000-0000-000000000002', 'USER')");

    // a membership for a user id that exists nowhere: the database says no
    assertThatThrownBy(() ->
            jdbc.update(
                "insert into identity.memberships (user_id, organization_id, role_id) "
                    + "values ('aaaaaaaa-0000-0000-0000-00000000dead', "
                    + "'bbbbbbbb-0000-0000-0000-000000000002', "
                    + "'cccccccc-0000-0000-0000-000000000002')"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void theSeededAdminStaysOutOfOrdinaryRuns() {
    // These tests run WITHOUT the "local" profile - exactly like a real
    // environment. The db/local-seed folder is therefore not in Flyway's
    // folder list, so the admin must not exist. This is the guard the plan
    // demands: the seed provably does not run outside the local profile.
    final Integer admins =
        jdbc.queryForObject(
            "select count(*) from identity.users where username = 'admin'", Integer.class);
    assertThat(admins).isZero();
  }
}
