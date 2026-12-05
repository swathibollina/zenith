# ADR-0006: One model per layer

## Context

catalog-service now carries three Java shapes for the same business concept.
An event exists as:

- web DTOs (`CreateEventRequest`, `EventResponse`, ...) — the JSON promise
  made to API clients;
- the domain aggregate (`Event` with its value objects) — the rules;
- JPA entities (`EventEntity`, `PriceTierEntity`) — the table rows, added in
  Task 1.10.

Each pair is connected by a mapper: the web mapper at the front border, the
persistence adapter at the back border. Three copies of "an event" look like
waste, and every new field must now be added three times. This ADR answers:
should the copies be collapsed into fewer classes?

## Options considered

1. **One class wears all three hats** — put `@Entity` and JSON annotations
   directly on the domain aggregate. Least typing today. Rejected: the three
   jobs make incompatible demands. JPA requires a no-argument constructor,
   mutable fields, and identity by id; the JSON layer wants permissive
   parsing and externally stable names; the domain forbids exactly these
   (objects born valid, no setters, invalid states unrepresentable). One
   class obeying all three lies to at least one. Worse, the coupling works
   like a ratchet: a column rename, a JSON rename, and a Java rename become
   the SAME change, so the database schema and unknown API clients chain the
   domain down — refactoring stops being safe exactly where it matters most.
2. **Two models** — separate DTOs, but the domain aggregate doubles as the
   JPA entity. Rejected for the same reason at the storage border alone: the
   no-arg constructor and setters JPA needs would hollow out the aggregate's
   invariants, undoing the whole value of the rich domain model.
3. **Three models, two mappers** (chosen) — each layer owns a shape built
   for its one job; the borders translate.

## Decision

One model per layer, translated at the borders:

- `adapter/in/web` speaks DTOs, shaped by the OpenAPI contract;
- `application` and `domain` speak the aggregate and its value objects;
- `adapter/out/persistence` speaks entities, shaped by the Flyway schema.

No `jakarta.persistence` and no JSON annotations in the domain, ever —
`grep -r "jakarta.persistence" services/catalog-service/src/main/java/com/pavan/zenith/catalog/domain/`
must stay empty. Mappers are hand-written and deliberately boring.

## Consequences

- Bad, accepted, and stated honestly: adding one field means touching three
  classes and two mappers.
- Good: each shape changes only for its own reason. A column rename touches
  entity + adapter; a JSON rename touches DTO + web mapper; neither reaches
  the domain, and a domain refactor reaches neither public contract.
- Good: schema and API evolve deliberately (migrations, contract snapshots)
  instead of accidentally through a Java rename.
- Good: the domain stays testable with plain `new`, no Spring, no Jackson,
  no database.
- Bad, accepted: mapper code is dull and must be kept in sync; the compiler,
  the snapshot test, and (from Task 1.11) integration tests catch drift.