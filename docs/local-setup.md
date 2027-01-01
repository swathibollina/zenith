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

```bash
cd services/identity-service
mkdir -p local
keytool -genkeypair -alias zenith-jwt -keyalg RSA -keysize 2048 \
  -storetype PKCS12 -keystore local/identity-keystore.p12 \
  -storepass dev-keystore-password -dname "CN=zenith-identity" -validity 3650
```

Path, password and alias can be overridden with JWT_KEYSTORE_PATH,
JWT_KEYSTORE_PASSWORD and JWT_KEY_ALIAS. Without the file the service still
boots - on a throwaway key, with a WARN in the log. Fine for CI, wrong for
anything real: every restart would kill every token.

## Local admin user (Task 2.1 Step 9)

identity-service seeds one admin user - but ONLY when started with the
`local` profile. `make run` and `make debug` (next section) switch that
profile on by themselves, because identity-service ships an
`application-local.yml`:

```bash
make run s=identity
```

## Running and debugging a service

Docker must be up first (`make up`) - every service needs Postgres.

There are two commands, and that is the whole story:

```bash
make run   s=identity    # just run it
make debug s=identity    # run it AND let VS Code pause the code
```

The name is a prefix, so `s=identity`, `s=ident` and `s=identity-service` are
all the same thing. Leave `s=` off entirely and you get a numbered menu of
every service in the repo.

A service runs in the foreground and keeps its terminal. Stop it with
`Ctrl+C`.

### What "debug mode" actually changes

Nothing about your app's address. The service listens on the SAME HTTP port
either way, so Postman never changes:

| Started with            | Your app (Postman) | Debugger (VS Code only) |
| ----------------------- | ------------------ | ----------------------- |
| `make run s=identity`   | 8082               | -                       |
| `make debug s=identity` | 8082               | 5082                    |

The second port is NOT a web address - it does not speak HTTP and nothing but
the debugger ever connects to it. Debug mode adds a side door for VS Code; it
never moves the front door.

The command prints both numbers when it starts, so there is nothing to
memorise:

```
Starting identity-service (profile: local)
  HTTP   http://localhost:8082
  Debug  attach to port 5082
```

### Running more than one service

**One terminal per service.** That is the entire rule. A terminal holds one
service until you stop it, so a second service needs a second terminal
(`` Ctrl+Shift+` `` opens one in VS Code).

The modes do not have to match. Any service can be in any mode, whatever the
others are doing:

| What you want           | First terminal          | Second terminal        |
| ----------------------- | ----------------------- | ---------------------- |
| Both normal             | `make run s=identity`   | `make run s=catalog`   |
| Both debuggable         | `make debug s=identity` | `make debug s=catalog` |
| Debug identity only     | `make debug s=identity` | `make run s=catalog`   |
| Debug catalog only      | `make run s=identity`   | `make debug s=catalog` |

**Start identity-service first** in every one of those rows: the other
services check tokens against the keys it publishes, so they want it up
before they are.

The terminals are completely independent. `Ctrl+C` stops only the service in
that terminal, and you can restart one without disturbing the other. Nothing
is shared and no port is shared, so no combination of modes can clash.

A third service added later changes none of this: a third terminal, `make run
s=<name>` or `make debug s=<name>`.

### Attaching VS Code (debug mode only)

`make debug` only opens the door - it does not open VS Code. Attaching is a
separate step, and the service runs normally whether or not you ever do it.
Services started with `make run` skip this section entirely.

1. `Cmd+Shift+D` to open Run and Debug.
2. In the dropdown at the top, pick **Attach to identity-service (5082)**.
3. Press `F5`. The status bar turns orange once you are attached.

Then click in the gutter left of a line number to set a breakpoint and send
your request. The code stops there, and the Variables panel shows the live
values. `F10` steps over a line, `F11` steps into a call, `F5` continues.

**To debug two services at once, attach twice** - once per service. Pick
**Attach to catalog-service (5080)** and press `F5` again. Both sessions run
side by side and both appear in the Call Stack panel; the step buttons act on
whichever session is selected there, so click the one you mean before
stepping.

Each entry is wired to one fixed port, so there is nothing to pick and no way
to land on the wrong service. Giving a new service its own entry is a copy of
one block in `.vscode/launch.json`, with the name and port changed to the two
numbers `make debug` printed:

```json
{
  "type": "java",
  "name": "Attach to orders-service (5083)",
  "request": "attach",
  "hostName": "127.0.0.1",
  "port": 5083
}
```

Until that block exists, **Attach to a Zenith service (pick process)** covers
it. That one lists every running Java process, and two of them belong to each
service: pick the one showing `-agentlib:jdwp` and your debug port, not the
one showing `-classpath .../maven/...`, which is only the launcher.

### Ports, and why you never pick them

A service's HTTP port is its own business: it declares it in its
`application.yml` (Spring's 8080 if it says nothing). The debug port is then
that number minus 3000 - same last digits, easy to read off each other, and
in the 5000s where Java debuggers conventionally live. The 9000s are avoided
on purpose: MinIO (9000, 9001) and Kafka (9092) live there.

| Service          | HTTP | Debug |
| ---------------- | ---- | ----- |
| catalog-service  | 8080 | 5080  |
| identity-service | 8082 | 5082  |

Nothing lists these by hand. A new service under `services/` appears in the
menu as soon as it exists, and its ports follow the same rule - so adding
services three through nine needs no setup at all.

Two safety nets, which behave differently on purpose:

- **HTTP port busy -> refuses to start.** That address is in your Postman
  collection, so moving it silently would be confusing. It almost always
  means a leftover instance; the message tells you to run `lsof -i :<port>`.
- **Debug port busy -> quietly uses the next free one** and says so
  (`attach to port 5083 (5082 was taken)`). The service itself is unaffected.
  The only consequence is that the service's fixed attach entry points at the
  usual port and will not connect for that run: either free the usual port, or
  attach with **Attach to a Zenith service (pick process)** that one time.