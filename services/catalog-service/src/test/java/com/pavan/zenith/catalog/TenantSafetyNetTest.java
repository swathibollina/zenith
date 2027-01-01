package com.pavan.zenith.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.pavan.zenith.catalog.adapter.out.persistence.EventJpaRepository;
import com.pavan.zenith.catalog.adapter.out.persistence.entity.EventEntity;
import com.pavan.zenith.common.ids.UuidV7;
import com.pavan.zenith.testing.integration.PostgresIntegrationTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.Session;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

// ============================================================================
// BREAK ONE MECHANISM ON PURPOSE - DOES THE OTHER STILL HOLD?
//
// Tenant isolation here is enforced twice, independently:
//
//   mechanism 1: the hand-written condition in every EventJpaRepository
//                query - (:orgId is null or e.orgId = :orgId);
//   mechanism 2: the declared Hibernate filter on EventEntity (the "net"),
//                which appends the organization check to every query in a
//                session once switched on.
//
// Redundancy is the point: one of them WILL eventually be missing on some
// code path - a new query written in a hurry, a refactor that drops a
// parameter. These tests stage exactly those accidents, one mechanism at a
// time, against rows planted for two organizations:
//
//   * a query with NO tenant condition at all, net up   -> still scoped;
//   * the net left down, hand-written condition alone   -> still scoped;
//   * and the net's known hole, pinned honestly: a direct lookup by id
//     walks past the net - the reason the hand-written conditions must
//     never be "cleaned up" as redundant.
//
// The tests steer the session by hand (enable the filter / leave it off)
// instead of going through HTTP, because each mechanism must be observed
// ALONE - exactly the accident being rehearsed.
// ============================================================================
@SpringBootTest
class TenantSafetyNetTest extends PostgresIntegrationTest {

  private static final UUID ORG_A = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
  private static final UUID ORG_B = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

  @Autowired private EventJpaRepository jpa;
  @Autowired private TransactionTemplate transaction;

  @PersistenceContext private EntityManager entityManager;

  @Test
  void aQueryThatForgotTheTenantConditionIsStillScopedByTheNet() {
    plantEventOwnedBy(ORG_A, "Aurora Nights");
    plantEventOwnedBy(ORG_B, "Borealis Beats");

    // the staged accident: a query with NO tenant condition written at all
    // - exactly what a forgotten WHERE looks like. With the net up for org
    // A, Hibernate appends the organization check anyway.
    final List<String> titles =
        transaction.execute(status -> {
          raiseTheNetFor(ORG_A);
          return entityManager
              .createQuery("select e from EventEntity e", EventEntity.class)
              .getResultList()
              .stream()
              .map(EventEntity::getTitle)
              .toList();
        });

    assertThat(titles).containsExactly("Aurora Nights");
  }

  @Test
  void withTheNetDownTheHandWrittenConditionStillHolds() {
    final UUID eventOfA = plantEventOwnedBy(ORG_A, "Aurora Nights");

    // the other staged accident: the net is never raised (imagine the
    // aspect lost, the filter misdeclared). The hand-written condition in
    // the query is now the only wall - and it holds: org B asking with the
    // EXACT id gets nothing.
    transaction.executeWithoutResult(status -> {
      assertThat(jpa.findByIdWithTiers(eventOfA, ORG_B)).isEmpty();
      assertThat(jpa.findByIdWithTiers(eventOfA, ORG_A)).isPresent();
    });
  }

  @Test
  void theNetHasAHoleDirectIdLookupsWalkPastIt() {
    final UUID eventOfA = plantEventOwnedBy(ORG_A, "Aurora Nights");

    // pinned on purpose, so nobody ever "simplifies" the hand-written
    // conditions away: Hibernate's filter guards QUERIES only. A direct
    // lookup by primary key (entityManager.find - which is also what the
    // inherited jpa.findById does) ignores enabled filters entirely. Net up
    // for org B - and org A's row still comes back. THIS hole is why both
    // mechanisms exist, and why versionOf in the adapter had to stop using
    // the inherited findById.
    final EventEntity found =
        transaction.execute(status -> {
          raiseTheNetFor(ORG_B);
          return entityManager.find(EventEntity.class, eventOfA);
        });

    assertThat(found).isNotNull(); // the net alone did NOT protect this path
  }

  // ---------------------------------------------------------------- helpers

  // Switch the declared filter on for this session, exactly as the
  // TenantSafetyNet aspect does for a real request.
  private void raiseTheNetFor(final UUID orgId) {
    entityManager.unwrap(Session.class).enableFilter("tenantFilter").setParameter("orgId", orgId);
  }

  // Plant a minimal valid event row owned by the given organization -
  // straight through the table door, because the port stamps the owner from
  // the request and these tests run outside any request.
  private UUID plantEventOwnedBy(final UUID orgId, final String title) {
    final Instant start = Instant.now().plus(Duration.ofDays(30));
    final EventEntity entity = new EventEntity(UuidV7.newId());
    entity.setOrgId(orgId);
    entity.setTitle(title);
    entity.setVenueTimezone("Asia/Kolkata");
    entity.setStartsAt(start);
    entity.setEndsAt(start.plus(Duration.ofHours(3)));
    entity.setSalesStartAt(Instant.now());
    entity.setStatus("DRAFT");
    jpa.save(entity);
    return entity.getId();
  }
}
