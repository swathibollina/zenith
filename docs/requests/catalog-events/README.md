# Catalog event API - request payloads

One JSON file per request body, plus the URLs for the calls that take no
body. Every row below was verified against the running service on
2026-11-29 - the expected statuses are real, not aspirational.

## Start the service first

```bash
mvn -pl services/catalog-service spring-boot:run
```

Wait for `Tomcat started on port 8080`. Stop it later with Ctrl+C.

## The requests

Base URL: `http://localhost:8080`

| # | Request | Method and URL | Body file | Expected |
|---|---------|----------------|-----------|----------|
| 1 | Create event | `POST /api/events` | `create-event.json` | 201 + `Location` header |
| 2 | Create a second event (makes search interesting) | `POST /api/events` | `create-event-second.json` | 201 |
| 3 | Get one event | `GET /api/events/{id}` | none | 200 |
| 4 | Search - all events | `GET /api/events` | none | 200 |
| 5 | Search - by title | `GET /api/events?titleContains=ragas` | none | 200 |
| 6 | Search - by status | `GET /api/events?status=PUBLISHED` | none | 200 (empty list until publish works) |
| 7 | Publish | `POST /api/events/{id}/publish` | none | 204 once the event has a tier; 409 `EVENT_HAS_NO_PRICE_TIER` until then |
| 8 | Create - blank title | `POST /api/events` | `create-event-invalid-blank-title.json` | 400 `VALIDATION_FAILED`, `errors[]` names `title` |
| 9 | Create - past dates | `POST /api/events` | `create-event-invalid-past-dates.json` | 400 `VALIDATION_FAILED` |
| 10 | Create - backwards dates (end before start) | `POST /api/events` | `create-event-invalid-backwards-dates.json` | 400 `VALIDATION_FAILED` |
| 11 | Create - missing fields (only title sent) | `POST /api/events` | `create-event-invalid-missing-fields.json` | 400 `VALIDATION_FAILED` |
| 12 | Create - unreal timezone | `POST /api/events` | `create-event-invalid-bad-timezone.json` | 400 `INVALID_REQUEST` |
| 13 | Get unknown id | `GET /api/events/00000000-0000-0000-0000-000000000000` | none | 404 `EVENT_NOT_FOUND` |
| 14 | Search - lowercase status | `GET /api/events?status=published` | none | 400 `INVALID_REQUEST` |

`{id}`: copy the UUID from the `Location` header that request 1 returns
(the Postman collection in this folder captures it automatically).

## Postman, two ways

Fastest: File > Import > drop `zenith-catalog.postman_collection.json`
from this folder. Every request is preconfigured; run them top to bottom.
Request 1 stores the new event's id in a collection variable, so requests
3 and 7 work without any copy-pasting.

Manual: New > HTTP. Pick the method, paste the URL, then for the POST
bodies open the Body tab, choose `raw`, pick `JSON` in the type dropdown,
and paste the content of the payload file. Send.

## Good to know

- Storage is in-memory until Task 1.10 brings a real database: restarting
  the service wipes every event, so always start with request 1.
- The valid payloads use 2027 dates. The edge rule demands future dates,
  so when the calendar catches up these files will start answering 400 -
  that is the rule working, not a bug. Move the dates forward.
- Since Task 1.8 every failure returns `application/problem+json` with a
  stable `code` (documented in `docs/error-codes.md`) and a `traceId`.
  The 500 warts this table used to carry are gone: refusals now answer
  404, 409 or 400 with a body that says which rule refused and why.
