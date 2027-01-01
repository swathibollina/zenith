package com.pavan.zenith.catalog.adapter.out.persistence;

import com.pavan.zenith.catalog.adapter.out.persistence.entity.EventEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

// ============================================================================
// WHAT THIS FILE IS
//
// An interface with no implementation written by us - on purpose. At startup
// Spring Data JPA reads it and GENERATES the implementing class in memory.
// The boot log line "Found 1 JPA repository interfaces" is Spring telling us
// it did exactly that. We declare WHAT we want to ask the database; Spring
// writes the repetitive HOW (open a connection, build the statement, read the
// result rows, map them back to objects).
//
// extends JpaRepository<EventEntity, UUID> says two things:
//   EventEntity -> the entity class this repository manages (and through its
//                  mapping, the `event` table)
//   UUID        -> the Java type of that entity's id field
// Extending it also inherits ready-made methods we never have to write:
// findById, save, deleteById, findAll, count ... The adapter class uses
// findById and save; the three methods below are our own queries.
//
// THE QUERY LANGUAGE (JPQL)
//
// The text inside @Query is JPQL, not SQL. JPQL looks like SQL but names
// JAVA things, not database things:
//     JPQL (what we write)         SQL (what Hibernate sends)
//     EventEntity e             -> the event table
//     e.startsAt                -> the starts_at column
//     e.tiers                   -> a join through price_tier.event_id
// Hibernate translates JPQL into real SQL using the @Column mappings on the
// entity classes. Values travel through named placeholders like :title -
// never glued into the query text - so user input always stays DATA and can
// never rewrite the query itself (the classic SQL injection attack).
//
// WHY SEARCH IS TWO QUERIES, NOT ONE
//
// A search page must come back with tiers included. Doing that in ONE query
// is a famous JPA trap: joining event with price_tier returns one result ROW
// per event-tier pair, so "limit 20" would count tier-rows, not events.
// Hibernate "helps" by fetching EVERYTHING and cutting the page in memory -
// silently, until the table grows and the service chokes. So we split:
//   step 1 (searchIdsFirstPage / searchIdsAfter): page the IDS only - cheap,
//          the database can answer it from the (starts_at, id) index;
//   step 2 (findPageWithTiers): load exactly those ids as full events with
//          tiers, with NO row limit - which is what makes the join safe.
// ============================================================================
public interface EventJpaRepository extends JpaRepository<EventEntity, UUID> {

  // ---------------------------------------------------------------------------
  // SINGLE-EVENT LOAD, TIERS INCLUDED - used by the adapter's findById AND
  // save. The naive jpa.findById(id) loads tiers LAZY, which works only while
  // the CALLER holds a transaction open (today's services all do). The moment
  // a caller without one appeared - the first integration test - touching the
  // tiers exploded with LazyInitializationException ("no session"). Loading
  // the tiers in the same query (fetch join) makes the entity complete on
  // arrival, so the port's promise no longer depends on who is calling.
  // `distinct` because the join duplicates the event once per tier row.
  // ---------------------------------------------------------------------------
  // arrival, so the port's promise no longer depends on who is calling.
  // `distinct` because the join duplicates the event once per tier row.
  //
  // THE TENANT CONDITION - the line every query in this file now carries:
  //
  //   (:orgId is null or e.orgId = :orgId)
  //
  // All organizations share this table; a request made on behalf of one of
  // them must only ever see that organization's rows, no matter how
  // correct the id it asks for is. The condition is the same optional-
  // filter trick the search filters use: when the request carries a tenant,
  // rows of OTHER tenants simply do not exist for it; when it carries none
  // (security off, or an internal machine caller), the condition switches
  // itself off. Note what "does not exist" buys: asking for another
  // organization's event answers 404, not 403 - a 403 would confirm to a
  // guessing attacker that the id is real.
  // ---------------------------------------------------------------------------
  @Query(
      """
      select distinct e from EventEntity e
      left join fetch e.tiers
      where e.id = :id
        and (:orgId is null or e.orgId = :orgId)
      """)
  Optional<EventEntity> findByIdWithTiers(@Param("id") UUID id, @Param("orgId") UUID orgId);

  // ---------------------------------------------------------------------------
  // STEP-1 QUERY, FIRST PAGE: the caller has no bookmark yet, so we simply
  // start from the top of the sort order.
  //
  // Line by line:
  //   select e.id
  //       only ids here - full rows (and tiers) come later, in step 2.
  //   (:title is null or lower(e.title) like lower(concat('%', ..., '%')))
  //       the "optional filter" trick. If the caller did not filter by title,
  //       :title is null, the left half of the OR is true for every row, and
  //       the filter switches itself off. One query serves both filtered and
  //       unfiltered searches.
  //   lower(...) like lower(...)
  //       case-insensitive "title CONTAINS this text". In LIKE, % means
  //       "anything may stand here", so '%aurora%' matches any title with
  //       aurora somewhere inside; lower() on both sides makes Aurora and
  //       AURORA equal.
  //   cast(:title as string)
  //       because :title may be null, the database cannot guess the
  //       placeholder's type inside concat(); the cast states it plainly.
  //   (:status is null or e.status = :status)
  //       the same optional-filter trick, exact match this time.
  //   order by e.startsAt, e.id
  //       the fixed search order: soonest start first, id as tie-breaker so
  //       two events starting at the same moment always come back in the
  //       same order. It matches idx_event_starts_at_id, so the database can
  //       walk the index instead of sorting.
  //
  // Pageable (the last argument) carries "how many rows I want". The adapter
  // passes PageRequest.of(0, limit + 1): always page 0, because we never
  // skip rows with OFFSET (skip-counting gets slower the deeper the page);
  // and one row MORE than the page - a probe. If the extra row shows up, a
  // next page exists; the caller just never sees the probe row itself.
  // ---------------------------------------------------------------------------
  @Query(
      """
      select e.id from EventEntity e
      where (:title is null or lower(e.title) like lower(concat('%', cast(:title as string), '%')))
        and (:status is null or e.status = :status)
        and (:orgId is null or e.orgId = :orgId)
      order by e.startsAt, e.id
      """)
  List<UUID> searchIdsFirstPage(
      @Param("title") String title,
      @Param("status") String status,
      @Param("orgId") UUID orgId,
      Pageable pageable);

  // ---------------------------------------------------------------------------
  // STEP-1 QUERY, EVERY LATER PAGE: same filters and order as above, plus one
  // extra condition - the bookmark:
  //
  //   (e.startsAt > :afterStartsAt
  //        or (e.startsAt = :afterStartsAt and e.id > :afterId))
  //
  // The previous page ended at some row, and the client sent that row's
  // (startsAt, id) back as the cursor. "Strictly after the bookmark" means: a
  // LATER start time - or the SAME start time and a LARGER id (the same
  // tie-break the order-by uses). This is keyset pagination: we jump straight
  // to a VALUE the index can find, instead of counting rows to skip, so page
  // 50 costs the same as page 1.
  // ---------------------------------------------------------------------------
  @Query(
      """
      select e.id from EventEntity e
      where (:title is null or lower(e.title) like lower(concat('%', cast(:title as string), '%')))
        and (:status is null or e.status = :status)
        and (:orgId is null or e.orgId = :orgId)
        and (e.startsAt > :afterStartsAt
             or (e.startsAt = :afterStartsAt and e.id > :afterId))
      order by e.startsAt, e.id
      """)
  List<UUID> searchIdsAfter(
      @Param("title") String title,
      @Param("status") String status,
      @Param("orgId") UUID orgId,
      @Param("afterStartsAt") Instant afterStartsAt,
      @Param("afterId") UUID afterId,
      Pageable pageable);

  // ---------------------------------------------------------------------------
  // STEP-2 QUERY: turn one page of ids into full events WITH tiers loaded.
  //
  //   where e.id in :ids
  //       only the page's events; Hibernate expands the list to in (?, ?, …).
  //   left join fetch e.tiers
  //       left  -> keep events that have ZERO tiers (a plain join drops them)
  //       fetch -> load the tiers INTO each entity now, in this one query.
  //                Without fetch the tiers stay lazy, and reading them later
  //                costs one extra query per event (the "N+1 queries" trap).
  //   select distinct e
  //       the join returns one row per event-tier pair, so an event with 3
  //       tiers arrives 3 times; distinct collapses the copies into one
  //       entity object each.
  //   order by e.startsAt, e.id
  //       `in` promises no order, but the page must come back in search
  //       order - so we say it again.
  //
  // NO row limit here - the ids already are exactly one page. That is what
  // makes the fetch join safe (the trap is described in the file header).
  // ---------------------------------------------------------------------------
  // NO row limit here - the ids already are exactly one page. That is what
  // makes the fetch join safe (the trap is described in the file header).
  //
  // The tenant condition again, even though the ids came from an
  // already-scoped step-1 query - deliberately redundant. Isolation is the
  // one place where "this other query already checked" is not an argument:
  // queries get edited independently, and each must hold on its own.
  // ---------------------------------------------------------------------------
  @Query(
      """
      select distinct e from EventEntity e
      left join fetch e.tiers
      where e.id in :ids
        and (:orgId is null or e.orgId = :orgId)
      order by e.startsAt, e.id
      """)
  List<EventEntity> findPageWithTiers(@Param("ids") List<UUID> ids, @Param("orgId") UUID orgId);
}
