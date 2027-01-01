#!/usr/bin/env bash
#
# Start one Zenith service, with or without the Java debugger.
#
#   scripts/run-service.sh identity           normal mode
#   scripts/run-service.sh --debug identity   debugger listening
#   scripts/run-service.sh --debug            pick from a menu
#
# In debug mode the debug port is the service's HTTP port minus 3000, so
# identity-service on 8082 waits for the debugger on 5082 - same last digits,
# and in the 5000s where JDWP conventionally lives. The 9000s are deliberately
# avoided: MinIO (9000, 9001) and Kafka (9092) own that neighbourhood.
#
# Nothing here lists the services by hand: a new service under services/ is
# picked up the moment it exists, and it gets the "local" profile
# automatically if it ships an application-local.yml.
#
# Attach from VS Code with the "Attach to a Zenith service" configuration.

set -euo pipefail

cd "$(dirname "$0")/.."

debug=false
if [ "${1:-}" = "--debug" ]; then
  debug=true
  shift
fi

services=()
for dir in services/*/; do
  [ -f "${dir}pom.xml" ] && services+=("$(basename "$dir")")
done

if [ ${#services[@]} -eq 0 ]; then
  echo "No services found under services/" >&2
  exit 1
fi

# Resolve the argument against the service list: "identity", "identity-service"
# and "ident" all find identity-service.
service=""
if [ $# -ge 1 ] && [ -n "$1" ]; then
  for candidate in "${services[@]}"; do
    case "$candidate" in "$1"*) service="$candidate"; break ;; esac
  done
  if [ -z "$service" ]; then
    echo "No service matches '$1'. Available: ${services[*]}" >&2
    exit 1
  fi
else
  PS3="Select a service: "
  select candidate in "${services[@]}"; do
    [ -n "${candidate:-}" ] && service="$candidate" && break
  done
fi

resources="services/$service/src/main/resources"

# The HTTP port as the service itself declares it; Spring's default when it
# says nothing.
http_port=$(
  awk '
    /^server:/        { in_server = 1; next }
    in_server && /^[^[:space:]]/ { in_server = 0 }
    in_server && $1 == "port:"   { print $2; exit }
  ' "$resources/application.yml" 2>/dev/null
)
if [ -z "$http_port" ] && [ -f "$resources/application.properties" ]; then
  http_port=$(sed -n 's/^server\.port=\([0-9]*\).*/\1/p' "$resources/application.properties")
fi
http_port=${http_port:-8080}

# A service that ships an application-local.yml expects the local profile -
# that is where seeded users and other developer-only data live.
run_args=()
profile_note=""
if [ -f "$resources/application-local.yml" ]; then
  run_args+=(-Dspring-boot.run.profiles=local)
  profile_note=" (profile: local)"
fi

if lsof -iTCP:"$http_port" -sTCP:LISTEN -n >/dev/null 2>&1; then
  echo "Port $http_port is already in use - stop the other process first:" >&2
  echo "  lsof -i :$http_port" >&2
  exit 1
fi

echo "Starting $service$profile_note"
echo "  HTTP   http://localhost:$http_port"
if $debug; then
  # The preferred port mirrors the HTTP port's last digits. If something else
  # already owns it - Postgres sits on 5432, which a service on 8432 would ask
  # for - step up until a free one turns up. Nobody types this number: you
  # attach by picking the process in VS Code, so any free port will do.
  wanted=$((http_port - 3000))
  debug_port=$wanted
  while lsof -iTCP:"$debug_port" -sTCP:LISTEN -n >/dev/null 2>&1; do
    debug_port=$((debug_port + 1))
    if [ "$debug_port" -ge $((wanted + 50)) ]; then
      echo "No free debug port between $wanted and $debug_port" >&2
      exit 1
    fi
  done

  if [ "$debug_port" -eq "$wanted" ]; then
    echo "  Debug  attach to port $debug_port"
  else
    echo "  Debug  attach to port $debug_port ($wanted was taken)"
  fi
  run_args+=(-Dspring-boot.run.jvmArguments="-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:$debug_port")
fi
echo

exec mvn -pl "services/$service" spring-boot:run "${run_args[@]}"
