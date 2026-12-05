# Engineering notes

Running answers to "ask AI" prompts and design questions, tied to this
codebase. One dated entry per question.

## 2026-11-28 - When is Strategy over-engineering? (Task 1.5, Step 6)

Question asked: when is a Strategy pattern over-engineering compared to a
simple switch or a map of lambdas?

The three honest designs for picking a pricing behaviour:

1. A `switch` inside one method - zero ceremony, all logic in one place.
2. A map of lambdas - `Map<PricingRuleType, Function<PricingContext, Money>>`:
   look the function up by type, call it, no classes at all.
3. A Strategy hierarchy - what catalog-service has now.

Strategy earns its keep only when at least one of these is true:

- **Variants carry state.** FlatPricing holds its configured Money;
  TieredPricing holds a validated, defensively copied map with a price for
  each tier. Constructors with guards need classes; a lambda cannot refuse
  bad configuration at creation time.
- **Variants share steps.** The currency check, rounding and floor live once
  in AbstractPricingRule. A switch or a lambda map has no home for shared
  steps except "every branch must remember to call the helper".
- **The set is expected to grow.** A new rule is a new class plus one enum
  value and one factory line; nothing existing is reopened, and tests grow
  one file per rule instead of multiplying against old branches.
- **Variants deserve isolated tests.** Each rule has its own DomainTest file,
  so a failure names the guilty class.

All four are true in catalog-service, so the hierarchy is justified.

Where it would be over-engineering: two or three stateless one-liners with no
shared steps and no growth expected - say, if pricing were only "listed price"
versus "listed price times two". Then a switch inside one method is the honest
design, and five files of hierarchy would be ceremony. The factory keeping a
switch is the reminder: switch was never the disease; scattered, duplicated
switches were.

One-line criterion to say out loud: state, shared steps, growth, isolated
tests - no tick, no hierarchy.

## 2026-11-29 - Why edge validation plus domain guards is not duplication (Task 1.7, Step 4)

Question asked: I validate requests at the REST edge and my domain aggregates
re-check the same invariants. Why is that duplication correct rather than
redundant?

Four reasons, in the order I would say them:

1. **The edge is one door among many.** Bean Validation runs only on HTTP
   request bodies. A Kafka consumer (Phase 6), a scheduled job, another use
   case, a test, or a plain bug all reach the domain without ever passing a
   controller. A rule that lives only at the edge is a rule that holds only
   sometimes.
2. **They serve different audiences.** The edge's 400-with-field-names is a
   courtesy to the CLIENT: fast, polite, fixable. The domain exception is a
   guarantee to the SYSTEM: invalid state cannot exist, whoever is calling.
3. **They know different things.** An annotation sees one request body in
   isolation. The domain sees stored state and history: "this event is
   already published", "that tier code already exists", "sales already
   started" need the aggregate plus the clock - no @NotBlank can know them.
4. **They drift safely.** Someone relaxing an edge rule for a new client
   cannot silently relax the business rule; the domain still refuses, tests
   still fail, and the mistake surfaces instead of corrupting data.

Proof in code: EdgeBypassedDomainStillRefusesTest calls the records and use
cases directly - no controller, no @Valid - and every bad input still dies,
each at its proper depth (command guard, value object, aggregate).

One-line answer to say out loud: the edge is a courtesy you can bypass; the
domain guard is the guarantee you cannot.

## 2026-12-05 - Why UUIDv7 for primary keys, not UUIDv4 (Task 1.10, Step 2)

Question asked: why do random UUIDv4 primary keys hurt B-tree inserts, and
how does UUIDv7 avoid it?

- Postgres stores the primary-key index as a B-tree: every key kept in
  sorted order, packed into fixed-size 8 KB pages.
- A new key is filed where it SORTS, not where there is room.
- UUIDv4 keys are pure randomness, so a batch of inserts sorts into that
  many different places: many pages read, dirtied, split, written back.
- UUIDv7 keys start with the birth time in milliseconds, so keys born
  together sort together: the same batch lands on the last few pages.
- Prediction for Phase 3 to verify by measurement: bulk inserts with v7
  keys are faster and leave a less fragmented (smaller) index than v4.