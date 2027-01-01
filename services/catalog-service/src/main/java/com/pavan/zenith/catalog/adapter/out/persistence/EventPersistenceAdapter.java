package com.pavan.zenith.catalog.adapter.out.persistence;

import com.pavan.zenith.catalog.adapter.out.persistence.entity.EventEntity;
import com.pavan.zenith.catalog.adapter.out.persistence.entity.PriceTierEntity;
import com.pavan.zenith.catalog.application.port.in.EventCursor;
import com.pavan.zenith.catalog.application.port.in.EventPage;
import com.pavan.zenith.catalog.application.port.in.SearchEventsCriteria;
import com.pavan.zenith.catalog.application.port.out.EventRepository;
import com.pavan.zenith.catalog.domain.model.DateRange;
import com.pavan.zenith.catalog.domain.model.Event;
import com.pavan.zenith.catalog.domain.model.PriceTier;
import com.pavan.zenith.catalog.domain.model.Reason;
import com.pavan.zenith.catalog.domain.model.TierCode;
import com.pavan.zenith.common.ids.UuidV7;
import com.pavan.zenith.common.values.Money;
import com.pavan.zenith.security.TenantContext;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

// ============================================================================
// WHAT THIS FILE IS
//
// The production implementation of the EventRepository port - a translator
// standing between two languages:
//
//     application side              database side
//     Event, DateRange, Money  <->  EventEntity, PriceTierEntity (table rows)
//
// The use cases only ever talk to the port interface. Until Task 1.10 Spring
// served that port with InMemoryEventRepository (a map in memory); now it
// injects THIS class instead, and not one use case changed - that swap is the
// whole point of ports and adapters.
//
// All actual database talk happens in EventJpaRepository (the field `jpa`);
// this class only converts between the two languages and makes decisions.
// The fake now lives on the test side, where use-case tests still run on it
// for speed.
//
// TENANT ISOLATION (the part of this file with teeth): all organizations
// share the event table, so every read here is scoped to the caller's
// organization, and every new row is stamped with it. The organization
// comes from TenantContext - the per-request pocket a platform-security
// filter fills from the caller's VERIFIED token - never from anything a
// client typed into a request. When a request carries no tenant (security
// off, or an internal machine caller), the scope switches itself off; the
// day every caller is guaranteed to carry one, the helper at the bottom
// hardens into TenantContext.require().
// ============================================================================
@Component
public class EventPersistenceAdapter implements EventRepository {

  private final EventJpaRepository jpa;

  public EventPersistenceAdapter(final EventJpaRepository jpa) {
    this.jpa = jpa;
  }

  // Look up one event by id, tiers loaded in the same query (fetch join), so
  // the result is complete on arrival whether or not the caller holds a
  // transaction open.
  //
  // History: this used to be jpa.findById(id) with the tiers left LAZY. It
  // worked - but only because every caller happened to wrap the call in
  // @Transactional, keeping a session open while toDomain touched the tiers.
  // The first integration test called the port directly, without one, and
  // got LazyInitializationException ("no session"). The port's promise must
  // not depend on who is calling, so the adapter now loads everything itself.
  //
  // findByIdWithTiers returns Optional<EventEntity> - a box that either holds
  // the row or is empty. ".map(EventPersistenceAdapter::toDomain)" means: IF
  // the box holds a row, convert it to a domain Event; if it is empty, stay
  // empty. (The :: form is only a shorter spelling of
  // ".map(entity -> toDomain(entity))".)
  // Scoped: another organization's event comes back EMPTY from here, and
  // the use case turns empty into the same 404 a truly unknown id gets -
  // so a guessed id confirms nothing.
  @Override
  public Optional<Event> findById(final UUID id) {
    return jpa.findByIdWithTiers(id, currentOrgOrNull()).map(EventPersistenceAdapter::toDomain);
  }

  // Store the current state of an event - insert OR update, the caller never
  // cares which (the in-memory map behaved the same with put(id, event)).
  //
  //   1. Load the existing row - or start a fresh EventEntity if none exists.
  //   2. Copy the domain object's values onto it.
  //   3. Hand it to Hibernate.
  //
  // Hibernate then "dirty checks": it compares the values it loaded with the
  // values we set and writes an UPDATE only if something really changed - a
  // save where nothing moved produces NO SQL at all (and so no @Version
  // bump). A fresh entity becomes INSERTs: the event row, then one price_tier
  // row per tier (the cascade on the tiers list carries the children along).
  @Override
  public void save(final Event event) {
    // Loaded WITH tiers (fetch join): syncTiers below compares the existing
    // tier rows, so they must arrive already loaded - same no-session story
    // as findById above. Scoped load: a caller can only ever be updating a
    // row its own organization can see.
    final EventEntity entity =
        jpa.findByIdWithTiers(event.id(), currentOrgOrNull())
            .orElseGet(() -> newEntityOwnedByCaller(event.id()));
    copyScalars(event, entity);
    syncTiers(event, entity);
    jpa.save(entity);
  }

  // A brand-new row is stamped with its owner exactly once, at birth, from
  // the caller's verified token (updatable = false on the column makes the
  // stamp permanent). Rows born without a tenant stay unowned - see the V2
  // migration for why that is allowed for now.
  private static EventEntity newEntityOwnedByCaller(final UUID id) {
    final EventEntity entity = new EventEntity(id);
    entity.setOrgId(currentOrgOrNull());
    return entity;
  }

  // "How many times has this event been saved?" The answer becomes the ETag
  // clients see, and If-Match checks against it.
  //
  // Two counting systems meet here:
  //   the port's contract (what clients were promised): counts SAVES,
  //       so the first save answers 1;
  //   Hibernate's @Version column: counts UPDATES,
  //       so a freshly inserted row holds 0.
  // Same history, different starting point - the adapter translates by
  // adding 1 at the border. In psql you will see version = 1 while the API
  // answers ETag "2"; both describe the same fact.
  //
  // Unknown id -> 0, exactly like the fake (the use case 404s before any
  // version talk matters).
  //
  // CAUTION, learned the careful way: this used to call jpa.findById - the
  // convenience method INHERITED from JpaRepository. Inherited methods know
  // nothing about our tenant condition, so that one line would have let any
  // organization probe the version (and so the existence) of any other's
  // event. Every read in this adapter now goes through our own scoped
  // queries; the free ones are exactly the ones that bypass the wall.
  @Override
  public long versionOf(final UUID id) {
    return jpa.findByIdWithTiers(id, currentOrgOrNull())
        .map(entity -> entity.getVersion() + 1)
        .orElse(0L);
  }

  // One page of search results, plus the bookmark for the next page.
  //
  // Step 1 - the probe: ask for limit + 1 row ids. PageRequest.of(0, n)
  //          means "the first n rows" - always page 0, because the bookmark
  //          condition already positions us; we never skip-count with OFFSET.
  //          If the extra id arrives, we KNOW a next page exists.
  // Step 2 - no cursor -> first page from the top; cursor -> only rows
  //          strictly after it.
  // Step 3 - cut the probe row off; the caller sees at most `limit` events.
  // Step 4 - load those ids as full events WITH tiers (one query), convert
  //          each entity to a domain Event.
  // Step 5 - if the probe said there is more, the next cursor is simply the
  //          last row of THIS page (its startsAt + id).
  @Override
  public EventPage search(final SearchEventsCriteria criteria) {
    final Pageable probe = PageRequest.of(0, criteria.limit() + 1);
    final String title = criteria.titleContains();
    // the entity stores status as plain text ("PUBLISHED"), so the enum
    // becomes its name - or stays null when the caller did not filter on it
    final String status = criteria.status() == null ? null : criteria.status().name();

    // every step of the search runs inside the caller's organization
    final UUID orgId = currentOrgOrNull();

    final List<UUID> ids =
        criteria.after() == null
            ? jpa.searchIdsFirstPage(title, status, orgId, probe)
            : jpa.searchIdsAfter(
                title, status, orgId, criteria.after().startsAt(), criteria.after().id(), probe);

    final boolean thereIsMore = ids.size() > criteria.limit();
    final List<UUID> pageIds = thereIsMore ? ids.subList(0, criteria.limit()) : ids;
    if (pageIds.isEmpty()) {
      return new EventPage(List.of(), null);
    }

    final List<Event> events =
        jpa.findPageWithTiers(pageIds, orgId).stream()
            .map(EventPersistenceAdapter::toDomain)
            .toList();

    final Event last = events.getLast(); // the final row of this page
    final EventCursor next = thereIsMore ? new EventCursor(last.dates().start(), last.id()) : null;
    return new EventPage(events, next);
  }

  // ---- entity -> domain: rebuild the aggregate from a row ----
  //
  // The Builder is the domain's reconstruction door: it rebuilds an Event in
  // WHATEVER state the row says - including CANCELLED - without re-running
  // business rules (a cancelled event must simply load as cancelled, not get
  // cancelled a second time). The value objects created here (ZoneId,
  // DateRange, Reason, TierCode, Money) each re-run their own small checks,
  // so a corrupted row can never sneak an invalid object into the
  // application.
  private static Event toDomain(final EventEntity entity) {
    final Event.Builder builder =
        Event.builder()
            .id(entity.getId())
            .title(entity.getTitle())
            .venueZone(ZoneId.of(entity.getVenueTimezone()))
            .dates(new DateRange(entity.getStartsAt(), entity.getEndsAt()))
            .salesStart(entity.getSalesStartAt())
            .status(Event.Status.valueOf(entity.getStatus()));
    if (entity.getCancellationReason() != null) {
      builder.cancellationReason(new Reason(entity.getCancellationReason()));
    }
    for (PriceTierEntity tier : entity.getTiers()) {
      builder.addTier(
          new PriceTier(
              new TierCode(tier.getCode()),
              new Money(tier.getPriceAmount(), tier.getPriceCurrency())));
    }
    return builder.build();
  }

  // ---- domain -> entity: copy the single-value fields onto the row ----
  //
  // ("Scalar" = one plain value: a text, a moment, a number - as opposed to
  // the tiers LIST, which syncTiers handles below.) Domain types unwrap into
  // column-friendly types here: ZoneId -> its text id, Reason -> its text,
  // the status enum -> its name.
  private static void copyScalars(final Event event, final EventEntity entity) {
    entity.setTitle(event.title());
    entity.setVenueTimezone(event.venueZone().getId());
    entity.setStartsAt(event.dates().start());
    entity.setEndsAt(event.dates().end());
    entity.setSalesStartAt(event.salesStart());
    entity.setStatus(event.status().name());
    entity.setCancellationReason(
        event.cancellationReason() == null ? null : event.cancellationReason().text());
  }

  // Bring the entity's tier rows in line with the domain's tiers - but ONLY
  // if they truly differ.
  //
  // Why the care: rebuilding the children on EVERY save would dirty the row
  // even when nothing changed, Hibernate would bump @Version, and replaying
  // the same PUT would stop being harmless - breaking a promise the API
  // makes. (Hibernate's dirty check protects the scalar fields this way for
  // free; this method is us doing the same by hand for the collection.)
  //
  // When they DO differ, we rebuild simply: clear all rows, add the new
  // ones. orphanRemoval turns the cleared rows into DELETEs; the cascade
  // turns the added ones into INSERTs. Diffing row by row would save a
  // little SQL on huge lists - tiers are a handful per event, so simple
  // wins.
  private static void syncTiers(final Event event, final EventEntity entity) {
    if (sameTiers(event, entity)) {
      return;
    }
    entity.clearTiers();
    for (PriceTier tier : event.tiers()) {
      entity.addTier(
          new PriceTierEntity(
              UuidV7.newId(), tier.code().value(), tier.price().amount(), tier.price().currency()));
    }
  }

  // Compare both sides as SETS of text keys: order must not matter, only
  // content.
  private static boolean sameTiers(final Event event, final EventEntity entity) {
    final Set<String> domainTiers = new HashSet<>();
    for (PriceTier tier : event.tiers()) {
      domainTiers.add(tierKey(tier.code().value(), tier.price().amount(), tier.price().currency()));
    }
    final Set<String> entityTiers = new HashSet<>();
    for (PriceTierEntity tier : entity.getTiers()) {
      entityTiers.add(tierKey(tier.getCode(), tier.getPriceAmount(), tier.getPriceCurrency()));
    }
    return domainTiers.equals(entityTiers);
  }

  // The caller's organization in the column's type (uuid) - or null when
  // this request carries no tenant at all (security off, or an internal
  // machine caller). Null makes the tenant condition in every query switch
  // itself off. The value is read from TenantContext, the per-request
  // pocket filled from the VERIFIED token - the one source a client cannot
  // type into.
  private static UUID currentOrgOrNull() {
    return TenantContext.get().map(UUID::fromString).orElse(null);
  }

  // One tier flattened into comparable text, e.g. "VIP|1500|INR".
  // stripTrailingZeros: the database answers 1500.00 where the domain may
  // carry 1500.0 or 1500 - same money, different decimal dressing, and
  // BigDecimal.equals() would call them different. Normalize, then compare.
  private static String tierKey(
      final String code, final java.math.BigDecimal amount, final String currency) {
    return code + "|" + amount.stripTrailingZeros().toPlainString() + "|" + currency;
  }
}
