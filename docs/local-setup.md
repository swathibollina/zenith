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

## JWT signing key (Task 2.1 Step 4)

The identity-service signs tokens with a key pair kept in a keystore file.
The file is NOT in git (`.gitignore` blocks `*.p12`). Every developer makes
their own, once:

​```bash
cd services/identity-service
mkdir -p local
keytool -genkeypair -alias zenith-jwt -keyalg RSA -keysize 2048 \
  -storetype PKCS12 -keystore local/identity-keystore.p12 \
  -storepass dev-keystore-password -dname "CN=zenith-identity" -validity 3650
​```

Path, password and alias can be overridden with JWT_KEYSTORE_PATH,
JWT_KEYSTORE_PASSWORD and JWT_KEY_ALIAS. Without the file the service still
boots - on a throwaway key, with a WARN in the log. Fine for CI, wrong for
anything real: every restart would kill every token.

## Local admin user (Task 2.1 Step 9)

identity-service seeds one admin user - but ONLY when started with the
`local` profile:

```bash
mvn -pl services/identity-service spring-boot:run -Dspring-boot.run.profiles=local