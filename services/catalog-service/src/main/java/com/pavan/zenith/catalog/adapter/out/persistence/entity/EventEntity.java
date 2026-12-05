package com.pavan.zenith.catalog.adapter.out.persistence.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

// The database-side shape of an event: one field per column of the "event"
// table from V1__catalog_baseline.sql, and nothing else. Everything JPA
// wants - mutable fields, a no-arg constructor, annotations - lives here,
// in the adapter, so the domain Event stays plain Java with real rules.
// Never put Lombok's @Data on an entity: it builds equals/hashCode out of
// every mutable field (a HashSet loses the object when a field changes -
// the Task F2.8 bug) and a toString that walks the LAZY tiers list, firing
// a surprise query. Identity here is the id, nothing else - see the bottom.
@Entity
@Table(name = "event")
public class EventEntity {

  // No @GeneratedValue: this service mints its own ids (UuidV7) before the
  // row ever reaches the database.
  @Id private UUID id;

  private String title;

  @Column(name = "venue_timezone")
  private String venueTimezone;

  @Column(name = "starts_at")
  private Instant startsAt;

  @Column(name = "ends_at")
  private Instant endsAt;

  @Column(name = "sales_start_at")
  private Instant salesStartAt;

  // Plain text, not the domain enum: the entity speaks the column's
  // language; translating DRAFT-the-string to Status.DRAFT is mapper work.
  private String status;

  @Column(name = "cancellation_reason")
  private String cancellationReason;

  // Hibernate stamps these on insert / on every update. The DB defaults in
  // V1 still matter for rows born outside Hibernate (psql, scripts).
  @CreationTimestamp
  @Column(name = "created_at", updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "updated_at")
  private Instant updatedAt;

  // The optimistic-lock counter backing the API's ETag/If-Match. Hibernate
  // writes 0 on insert, adds 1 on every real update, and refuses a write
  // whose in-memory version no longer matches the row's.
  @Version private long version;

  // The plan's rule: fetch mode written out on EVERY association, so no
  // default ever surprises us. Cascade ALL + orphanRemoval: tier rows live
  // and die with their event - exactly an aggregate's child.
  @OneToMany(
      mappedBy = "event",
      cascade = CascadeType.ALL,
      orphanRemoval = true,
      fetch = FetchType.LAZY)
  private List<PriceTierEntity> tiers = new ArrayList<>();

  protected EventEntity() {
    // JPA needs a no-arg constructor; protected keeps everyone else out.
  }

  public EventEntity(final UUID id) {
    this.id = id;
  }

  // One method maintains both sides of the relation - forgetting the back
  // reference is the classic "why is event_id null" insert failure.
  public void addTier(final PriceTierEntity tier) {
    tier.setEvent(this);
    tiers.add(tier);
  }

  public void clearTiers() {
    // orphanRemoval turns "left the list" into "DELETE the row".
    for (PriceTierEntity tier : tiers) {
      tier.setEvent(null);
    }
    tiers.clear();
  }

  public UUID getId() {
    return id;
  }

  public String getTitle() {
    return title;
  }

  public void setTitle(final String title) {
    this.title = title;
  }

  public String getVenueTimezone() {
    return venueTimezone;
  }

  public void setVenueTimezone(final String venueTimezone) {
    this.venueTimezone = venueTimezone;
  }

  public Instant getStartsAt() {
    return startsAt;
  }

  public void setStartsAt(final Instant startsAt) {
    this.startsAt = startsAt;
  }

  public Instant getEndsAt() {
    return endsAt;
  }

  public void setEndsAt(final Instant endsAt) {
    this.endsAt = endsAt;
  }

  public Instant getSalesStartAt() {
    return salesStartAt;
  }

  public void setSalesStartAt(final Instant salesStartAt) {
    this.salesStartAt = salesStartAt;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(final String status) {
    this.status = status;
  }

  public String getCancellationReason() {
    return cancellationReason;
  }

  public void setCancellationReason(final String cancellationReason) {
    this.cancellationReason = cancellationReason;
  }

  public long getVersion() {
    return version;
  }

  public List<PriceTierEntity> getTiers() {
    return tiers;
  }

  // Identity, not data: two entity objects are the same thing exactly when
  // they carry the same id. Fields change across a row's life; identity
  // does not. Our ids are assigned at construction, never by the database,
  // so id is never null in practice - the guard is pure defense.
  @Override
  public boolean equals(final Object other) {
    if (this == other) {
      return true;
    }
    if (!(other instanceof EventEntity that)) {
      return false;
    }
    return id != null && id.equals(that.id);
  }

  @Override
  public int hashCode() {
    return id != null ? id.hashCode() : getClass().hashCode();
  }
}
