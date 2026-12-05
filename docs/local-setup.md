## Integration tests (Task 1.11)

- Integration tests start a real `postgres:17-alpine` via Testcontainers, so
  **Docker must be running** for `mvn test`.
- Container **reuse** (warm starts in seconds) needs a one-time opt-in on each
  machine: add `testcontainers.reuse.enable=true` to
  `~/.testcontainers.properties`. Never committed; CI stays cold on purpose.
- **Isolation strategy: truncate before each test** (see the comment on
  `PostgresIntegrationTest`). Rejected alternative: transactional rollback -
  it cannot undo commits made outside the test's transaction (e.g. requests
  served over real HTTP), so the suite would look isolated while leaking rows.
- **`make smoke` is the project's heartbeat**: one golden-path test (create ->
  publish -> read back) over real HTTP against real Postgres. Needs only
  Docker; it brings its own database and builds platform modules from source.
- **After changing anything under `platform-*`, reinstall before running a
  single service's tests** (`mvn -q -N install && mvn -q -pl platform-testing
  install -DskipTests`): single-module runs take platform code from `~/.m2`,
  and a stale jar there once made the suite fail randomly for a full
  afternoon.