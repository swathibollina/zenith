package com.pavan.zenith.catalog.adapter.out.persistence;

import com.pavan.zenith.security.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.UUID;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.hibernate.Session;
import org.springframework.stereotype.Component;

// ============================================================================
// THE SENTRY THAT RAISES THE NET.
//
// EventEntity declares a named tenant filter (see the annotations there):
// once switched on for a database session, Hibernate appends the
// organization check to every query touching events - including any future
// query whose author forgot the hand-written condition. But a declared
// filter starts OFF; someone must switch it on for each unit of work.
//
// That someone is this class. @Aspect + @Before mean: run the method below
// automatically, just before every public method of the persistence
// adapter - one declaration here instead of a line to remember in every
// adapter method, today's and tomorrow's.
//
// By the time an adapter method starts, the use case's @Transactional has
// already opened the database session, so the filter lands on the session
// the queries will actually use. When the request carries no tenant
// (security off, or an internal machine caller), nothing is switched on
// and queries behave exactly as before.
// ============================================================================
@Aspect
@Component
public class TenantSafetyNet {

  // The shared doorway to the current database session. "unwrap(Session)"
  // below asks it for the real Hibernate session behind the JPA standard's
  // interface - filters are a Hibernate feature, not a JPA one.
  @PersistenceContext private EntityManager entityManager;

  @Before(
      "execution(public * com.pavan.zenith.catalog.adapter.out.persistence.EventPersistenceAdapter.*(..))")
  void raiseTheNet() {
    TenantContext.get()
        .ifPresent(orgId ->
            entityManager
                .unwrap(Session.class)
                .enableFilter("tenantFilter")
                .setParameter("orgId", UUID.fromString(orgId)));
  }
}
