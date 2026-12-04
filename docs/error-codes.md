# Error codes

Every error response on this platform is `application/problem+json` (RFC 9457) and carries
two extra fields: a stable `code` and a `traceId`.

**The one rule that never bends: a `code` never changes once published.** Clients branch on
`code` in their programs. The human sentence in `detail` may be reworded freely at any time -
which is exactly why no client may ever string-match on it.

**The status rule (written down so the next exception maps itself):**

- **404 NOT_FOUND** - the thing the request points at does not exist.
- **409 STATE_CONFLICT** - the request is fine, but the resource's *current state* forbids it.
  Change the state (or wait for it to change) and the same request could succeed.
- **422 UNPROCESSABLE** - the request can never succeed no matter what state the resource is
  in; retrying is pointless. *(No code uses this yet; the slot is reserved so no service
  invents its own convention.)*
- **400** - the request itself is faulty: fields that fail validation, values that cannot be
  translated (unknown enum name, unreal timezone), or a body the server cannot read.
- **500** - something unexpected broke on our side. The body says nothing except a `traceId`;
  the full story is in our logs under that id.
- **412 PRECONDITION_FAILED** - the request said "apply this only if the resource is still at the version I read" (the `If-Match` header), and it no longer is. GET the fresh state and retry.

## Platform codes (produced by `platform-common`)

| Code | Status | When |
| --- | --- | --- |
| `VALIDATION_FAILED` | 400 | One or more request fields failed Bean Validation. Body carries `errors[]`, each entry naming a `field` and a `message`. Class-level rules (like date ordering) use the field name `request`. |
| `INVALID_REQUEST` | 400 | The request could not be translated: unknown enum value, unreal timezone, dates that must travel as a pair arriving alone. `detail` says which. |
| `REQUEST_REJECTED` | 400/405/415... | Spring itself refused the request before any controller ran: unreadable JSON, wrong media type, unsupported method. Status matches the refusal. |
| `UNEXPECTED_ERROR` | 500 | Nobody wrote a handler for what happened. Body carries only the `traceId`. |

## catalog-service codes

| Code | Status | Thrown by |
| --- | --- | --- |
| `EVENT_NOT_FOUND` | 404 | Any endpoint addressing an id no event has. |
| `EVENT_ALREADY_CANCELLED` | 409 | Rename/reschedule/relocate/publish on a cancelled event: a cancelled event stays cancelled. |
| `EVENT_ALREADY_PUBLISHED` | 409 | Publishing an event that is already published. |
| `EVENT_HAS_NO_PRICE_TIER` | 409 | Publishing an event before adding at least one price tier. |
| `SALES_START_IN_PAST` | 409 | Publishing while the sales start moment has already passed. |
| `DUPLICATE_TIER_CODE` | 409 | Adding a price tier whose code the event already has. |
| `EVENT_VERSION_STALE` | 412 | PUT carrying an `If-Match` version that is no longer current: someone saved the event after the client read it. |