# Performance measurements

Measured numbers only — never guesses. Every row records its conditions
(hardware, dataset, date, exact command), because a number without its
conditions is not a measurement.

Row numbers follow the master benchmark table (§10 of the project plan).

| # | Measurement | Baseline | After | Conditions |
| --- | --- | --- | --- | --- |
| 32 | Bytes saved by ETag/304 on event detail | 232 bytes per fetch | 0 bytes (304) | 2026-12-04, Apple Silicon MacBook (arm64), catalog-service on the in-memory repository; one draft event, no price tiers (232-byte JSON body). Commands below. |

## Row 32 — how it was measured (Task 1.9)

```bash
# full fetch: prints "200 232"
curl -s -o /dev/null -w '%{http_code} %{size_download}\n' localhost:8080/api/events/<id>

# conditional fetch with the current fingerprint: prints "304 0"
curl -s -o /dev/null -w '%{http_code} %{size_download}\n' \
  -H 'If-None-Match: "1"' localhost:8080/api/events/<id>