package com.pavan.zenith.identity.adapter.out.persistence;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

// ============================================================================
// THE DOOR TO THE IDENTITY TABLES (Task 2.1, Step 9).
//
// One small class owns every SQL question the service asks about people:
//
//   findUser(name)        - the stored row for a username (hash included)
//   rolesOf(name)         - the hats that user wears, via memberships
//   organizationOf(name)  - which organization their data lives under
//   permissionsOf(roles)  - the exact actions those hats allow
//
// The login lookup (UserDetailsService in AuthorizationServerConfig) uses
// the first two; the token-claims hook (TokenClaimsConfig) uses the last
// two. Keeping all four here means the rest of the code never sees SQL -
// and if these lookups ever need a cache, there is exactly one place to
// put it.
//
// Plain JDBC on purpose: four simple SELECTs do not need JPA entities.
// ============================================================================
public class IdentityDirectory {

  // One user as the DATABASE knows them. The hash is the '{argon2}...'
  // string from Step 8 - never a password.
  public record StoredUser(String username, String passwordHash, boolean enabled) {}

  private final JdbcTemplate jdbc;

  public IdentityDirectory(final JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  // The row for one username - or empty if no such user exists.
  public Optional<StoredUser> findUser(final String username) {
    return jdbc
        .query(
            "select username, password_hash, enabled from identity.users where username = ?",
            (row, rowNumber) ->
                new StoredUser(
                    row.getString("username"),
                    row.getString("password_hash"),
                    row.getBoolean("enabled")),
            username)
        .stream()
        .findFirst();
  }

  // The hats the user wears, read through the memberships table.
  public List<String> rolesOf(final String username) {
    return jdbc.queryForList(
        "select r.name from identity.memberships m "
            + "join identity.users u on u.id = m.user_id "
            + "join identity.roles r on r.id = m.role_id "
            + "where u.username = ? order by r.name",
        String.class,
        username);
  }

  // Which organization the user's data lives under. A user CAN belong to
  // several organizations (that is exactly why memberships is its own
  // table); until a chooser exists, the first one by id wins -
  // deterministic, and every local user today has exactly one anyway.
  public Optional<String> organizationOf(final String username) {
    return jdbc
        .queryForList(
            "select m.organization_id from identity.memberships m "
                + "join identity.users u on u.id = m.user_id "
                + "where u.username = ? order by m.organization_id",
            String.class,
            username)
        .stream()
        .findFirst();
  }

  // The exact actions a set of hats allows - deduplicated, alphabetical.
  public List<String> permissionsOf(final List<String> roles) {
    if (roles.isEmpty()) {
      return List.of();
    }
    // one ? per role name - JDBC has no direct "IN (list)" parameter
    final String marks = String.join(", ", Collections.nCopies(roles.size(), "?"));
    return jdbc.queryForList(
        "select distinct p.name from identity.permissions p "
            + "join identity.role_permissions rp on rp.permission_id = p.id "
            + "join identity.roles r on r.id = rp.role_id "
            + "where r.name in ("
            + marks
            + ") order by p.name",
        String.class,
        roles.toArray());
  }
}
