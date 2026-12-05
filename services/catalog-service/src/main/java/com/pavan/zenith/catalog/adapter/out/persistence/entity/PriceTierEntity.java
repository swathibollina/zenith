package com.pavan.zenith.catalog.adapter.out.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

// One row of the price_tier table. In the domain a tier is a value inside
// the Event aggregate; here it is its own table row with its own surrogate
// id, pointing back at its event through the foreign key.
@Entity
@Table(name = "price_tier")
public class PriceTierEntity {

  @Id private UUID id;

  // THE EAGER TRAP: @ManyToOne is the one association JPA loads eagerly by
  // default, quietly turning one query into many (the N+1 problem). LAZY,
  // written out, always.
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "event_id")
  private EventEntity event;

  private String code;

  @Column(name = "price_amount", precision = 12, scale = 2)
  private BigDecimal priceAmount;

  @Column(name = "price_currency")
  private String priceCurrency;

  @CreationTimestamp
  @Column(name = "created_at", updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "updated_at")
  private Instant updatedAt;

  // The table also carries a version column; it stays unmapped on purpose.
  // Optimistic locking guards the aggregate ROOT - tier rows only ever
  // change together with their event, under the event's version.

  protected PriceTierEntity() {
    // JPA needs a no-arg constructor; protected keeps everyone else out.
  }

  public PriceTierEntity(
      final UUID id, final String code, final BigDecimal priceAmount, final String priceCurrency) {
    this.id = id;
    this.code = code;
    this.priceAmount = priceAmount;
    this.priceCurrency = priceCurrency;
  }

  // Only EventEntity.addTier/clearTiers (same package) wire this side.
  void setEvent(final EventEntity event) {
    this.event = event;
  }

  public UUID getId() {
    return id;
  }

  public String getCode() {
    return code;
  }

  public BigDecimal getPriceAmount() {
    return priceAmount;
  }

  public String getPriceCurrency() {
    return priceCurrency;
  }

  // Same identity rule as every entity: the id and nothing else.
  @Override
  public boolean equals(final Object other) {
    if (this == other) {
      return true;
    }
    if (!(other instanceof PriceTierEntity that)) {
      return false;
    }
    return id != null && id.equals(that.id);
  }

  @Override
  public int hashCode() {
    return id != null ? id.hashCode() : getClass().hashCode();
  }
}
