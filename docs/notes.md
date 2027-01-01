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

## 2026-12-20 - Where exactly is a JWT validated?

Question asked: where exactly is my JWT validated - and can I point at it?

The one-sentence answer to say out loud: in `BearerTokenAuthenticationFilter`,
position 7 of the 14 filters in the service's security chain - it takes the
token out of the Authorization header and has it verified (signature against
identity's published public keys, then issuer, audience, and time window with
a small clock-skew allowance) before any controller runs.

The evidence, all from this codebase:

- The startup log announces the assembled chain: "Will secure any request
  with filters: ..." - fourteen names, `BearerTokenAuthenticationFilter`
  seventh.
- A request walked at TRACE logging prints
  `Invoking BearerTokenAuthenticationFilter (7/14)` followed by
  `Authenticated token`.
- `FilterChainPositionTest` injects the `SecurityFilterChain` bean, prints
  the same fourteen positions from plain Java, and pins three facts: the
  token check is present; our `TenantContextFilter` sits at exactly
  token-check-plus-one (it reads the verified token, so a position earlier
  would mean trusting an unverified one); the door policy
  (`AuthorizationFilter`) is last.

Three request shapes worth keeping straight:

- valid token: walks all fourteen filters, then the controller runs (200);
- no token at all: ALSO walks all fourteen - the token check quietly does
  nothing, the caller is labelled anonymous at 11, and the REFUSAL happens
  at the end, at `AuthorizationFilter` (401). Authentication ("who are
  you?", filter 7) and authorization ("may you enter?", filter 14) are
  different questions answered by different filters;
- broken token: refused AT filter 7 (401) - filters 8 to 14 never run.


## 2026-12-20 - How does @PreAuthorize work when the filter chain is long finished?

Question asked: the security filter chain runs before the controller - but
`@PreAuthorize` sits on a use-case method that runs much later, far from
anything web-related. Who actually performs that check?

The one-sentence answer to say out loud: not the annotation (an annotation
is inert metadata) - Spring wraps the annotated bean in a proxy, a generated
stand-in object that receives every call first, and the proxy's
method-security interceptor reads the caller from `SecurityContextHolder`
and evaluates the rule before deciding whether to forward the call to the
real method.

The evidence, all from this codebase (`MethodSecurityProxyTest`):

- Ask the application for the publish use case and print its class:
  `PublishEventService$$SpringCGLIB$$0` - a generated subclass, not the
  class we wrote. That `$$` name IS the proxy.
- Call it directly from a test, no HTTP anywhere: empty security context is
  refused ("who are you?"), wrong authorities are refused (the method-level
  twin of 403), the right authority lets the body run. The filter chain
  never participated - the proxy alone did all of it.
- Build the same object with plain `new`: the annotation is still on the
  method and does NOTHING - the body runs for a caller who never logged in.
  No proxy, no check.

The sentence to keep: annotations never enforce anything; filters and
proxies do. Same mechanism as `@Transactional` and the `@Timed` aspect -
and the same blind spot: a call that bypasses the proxy (plain `new`, or
one method calling another method of the same object through `this`) is
never intercepted.


## 2026-12-31 - What is IDOR, and why must the answer be 404 and not 403?

Question asked: a caller is fully authenticated and even has every
permission - what stops them from reading or changing another
organization's record by pasting its id into the URL?

The one-sentence answer to say out loud: IDOR (Insecure Direct Object
Reference) is the breach where a service checks WHO you are but forgets to
check WHETHER THE THING IS YOURS - and the defence is ownership checks in
the queries themselves (the tenant conditions plus the Hibernate filter),
with the refusal shaped as 404, because a 403 would confirm to a guessing
attacker that the id exists.

Three layers, three different questions - none can substitute for another:

- authentication (valid token?) answers "who are you?";
- authorization (@PreAuthorize, permissions) answers "may you do this KIND
  of action?";
- ownership (tenant-scoped queries) answers "on THIS record?" - the only
  layer IDOR cares about.

The evidence, all from this codebase (`IdorAttackIntegrationTest`): an
attacker with a valid token AND every permission in the system gets 404 on
the victim's exact id, for both the read path and the publish (write)
path - and the victim's draft is untouched afterwards, because the scoped
lookup came back empty and the use-case body never started.


## 2026-12-31 - Why store only a hash of an API key, and how is lookup still fast?

Question asked: if the api_keys table stores only hashes (so a stolen
database is useless), how does the service find the right row when a key
arrives - you cannot search a column of hashes?

The one-sentence answer to say out loud: store the key's first few
characters (the prefix) in the clear and indexed, look up candidate rows by
prefix, then confirm with a constant-time comparison of the full hash - one
indexed lookup plus one hash check, and the prefix alone opens nothing.

Two side points worth volunteering:

- the hash here is FAST (SHA-256), deliberately unlike password hashes:
  passwords are short and human-chosen so their hashes must be slow
  (Argon2id) to price out guessing, but an API key is 256 random bits -
  nothing to guess - and it is checked on every request, so a slow hash
  would only punish the server;
- the comparison is MessageDigest.isEqual (constant-time), because a
  normal equals() returns early at the first differing byte, and that
  timing difference can be measured remotely and used to reconstruct a
  secret byte by byte.

Evidence in `ApiKeyIntegrationTest`: a fresh key verifies and stamps
last_used_at; a tampered key with the correct prefix is refused by the
hash; expired and revoked keys are refused with a perfect hash; and
presenting what a database thief actually holds (the stored hash, the
stored prefix) opens nothing.


## 2027-01-01 - How do you sign outbound webhooks, and what stops a replay?

Question asked: a webhook receiver's URL is open to the whole internet -
how do they know a delivery really came from us, and how do we stop an
attacker from capturing one genuine delivery and resending it forever?

The one-sentence answer to say out loud: every delivery carries
HMAC-SHA256(secret, timestamp + "." + body) in an X-Signature header plus
the timestamp in X-Timestamp; the receiver recomputes the fingerprint with
its copy of the shared secret and also refuses anything whose timestamp is
more than a few minutes from its own clock - so forgeries fail the
signature, and captured genuine deliveries die of old age.

Why the timestamp is INSIDE the signed text, not just a header: an
attacker replaying an old capture cannot freshen the timestamp to sneak
back inside the window - changing it breaks the signature. The two checks
interlock.

Why HMAC and not a plain hash: a plain hash of the body proves nothing -
any forger can hash their own fake. HMAC mixes in a secret, so only a
holder of the secret can produce a matching fingerprint. And the
comparison is constant-time (MessageDigest.isEqual), as with any secret
comparison.

Evidence in `WebhookSignatureTest` (sender and receiver as two objects
with their own frozen clocks): fresh delivery passes with 90 seconds of
clock drift; one changed byte fails; a six-minute-old replay fails with a
perfect signature; a freshened timestamp fails; a forger with the wrong
secret fails; garbage headers answer false instead of crashing.