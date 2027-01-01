# Drives the local stack. `make help` (or just `make`) lists everything.
# Make's one hard rule: recipe lines start with a TAB, never spaces.

COMPOSE := docker compose -f deploy/compose/docker-compose.infra.yml

# Overridable from the command line: make up profile=core
profile ?= full

.DEFAULT_GOAL := help
.PHONY: help up down reset logs ps psql redis-cli topics test fmt smoke seed ci cd demo run debug

help: ## this menu
	@grep -E '^[a-zA-Z_-]+:.*?##' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*?## "} {printf "  make %-10s %s\n", $$1, $$2}'

up: ## start the stack and wait for healthy (make up profile=core|events|media|full)
	$(COMPOSE) --profile $(profile) up -d --wait
	@case "$(profile)" in media|full) $(COMPOSE) run --rm minio-init ;; esac

down: ## stop and remove containers; data survives in the volumes
	$(COMPOSE) down --remove-orphans

reset: ## DESTRUCTIVE factory reset: containers AND volumes gone
	$(COMPOSE) down -v --remove-orphans

secrets: ## used to check if any secrets are in code which can be mistakenly committed to git
	gitleaks dir . -v --no-banner

logs: ## follow logs (make logs s=kafka for one service)
	$(COMPOSE) logs -f $(s)

ps: ## status of every service
	$(COMPOSE) ps -a

psql: ## interactive SQL shell in Postgres
	docker exec -it infra-postgres-1 psql -U postgres -d app

redis-cli: ## interactive Redis shell
	docker exec -it infra-redis-1 redis-cli

topics: ## list Kafka topics
	docker exec infra-kafka-1 /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list

# One service in the foreground. Without s= it offers a menu. The debug
# variant also opens a debug port at the service's HTTP port minus 3000
# (8082 -> 5082), clear of MinIO and Kafka in the 9000s; attach from VS Code
# with "Attach to a Zenith service". See scripts/run-service.sh.
run: ## run one service normally (make run s=identity)
	@scripts/run-service.sh $(s)

debug: ## run one service with the debugger (make debug s=identity)
	@scripts/run-service.sh --debug $(s)

# ---------------------------------------------------------------------------
# Placeholders: the menu shows the destination before the road is built.
# Each becomes real in a named task; until then it prints one honest line.
# ---------------------------------------------------------------------------

test: ## run the Java tests
	@echo "placeholder: real once the first Maven module lands (Phase 0)"

fmt: ## format the code
	mvn spotless:apply

# The project's heartbeat (Task 1.11): one test walks the golden path -
# create an event, publish it, read it back - over real HTTP against real
# Postgres. Needs only Docker running; Testcontainers brings its own
# database, so the compose stack may be up, down, or absent.
#   -pl ... -am   build the service AND the platform modules it depends on
#                 from source, so a stale installed jar can never lie to us
#   -Dtest=...    run exactly the golden-path test
#   failIfNoSpecifiedTests=false   upstream modules have no test by that
#                 name; without this flag Maven would call that an error
smoke: ## the heartbeat: create -> publish -> read back, real HTTP to real Postgres
	mvn -q -pl services/catalog-service -am test -Dtest=GoldenPathSmokeTest -Dsurefire.failIfNoSpecifiedTests=false
	@echo "smoke: GREEN - created, published and read back over real HTTP"

seed: ## load demo data (will take scale=small|full from Task 3.1 on)
	@echo "placeholder: real in Task 3.1 - realistic data volume and a measured baseline"

ci: ## run the whole CI pipeline locally
	gitleaks dir . -v --no-banner
	mvn -B clean verify

cd: ## deploy pipeline
	@echo "placeholder: real in Task 13.4 - CI/CD pipeline"

demo: ## bring up the demo path end to end
	@echo "placeholder: real in Task 14.3 - demo path and interview preparation"