# Migra. Docker and make are the only prerequisites (ADR 0003).
# On Windows run make from WSL2. Pinned images come from versions.env (ADR 0001).

SHELL := /bin/sh
include versions.env
export

# The Maven gate runs as the caller, so its log in .data/ is never owned by root.
export MIGRA_UID := $(shell id -u)
export MIGRA_GID := $(shell id -g)
COMPOSE := docker compose --env-file versions.env --env-file .env
# Maven runs as the calling user, so build output is never owned by root. Local repository in .data/ (ignored).
M2_DIR := $(CURDIR)/.data/m2
AS_USER := --user $(MIGRA_UID):$(MIGRA_GID) -e HOME=/tmp
# Lets git inside tool containers read a repo owned by another uid (bind mount).
GIT_SAFE := -e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e GIT_CONFIG_VALUE_0=/repo
AGENT_BUILD_ARGS := --build-arg PYTHON_IMAGE=$(PYTHON_IMAGE) --build-arg UV_IMAGE=$(UV_IMAGE)
CONSOLE_BUILD_ARGS := --build-arg NODE_IMAGE=$(NODE_IMAGE) --build-arg PLAYWRIGHT_IMAGE=$(PLAYWRIGHT_IMAGE)
# The generator is Python standard library only; it reads the repo and writes only under .data/.
GEN := docker run --rm $(AS_USER) -e PYTHONDONTWRITEBYTECODE=1 -v "$(CURDIR):/repo:ro" -v "$(CURDIR)/.data:/data" \
	-w /repo/targets/generator $(PYTHON_IMAGE) python -m
SANDBOX_PYTHON := docker run --rm $(AS_USER) -e PYTHONDONTWRITEBYTECODE=1 -e PYTHONPATH=/sandbox/maven-gate \
	-v "$(CURDIR)/sandbox:/sandbox:ro" -v "$(CURDIR)/.data:/data:ro" -w /sandbox/maven-gate $(PYTHON_IMAGE) python
GEN_ROOTS := --targets /data/targets --oracles /data/oracle-store
SYNTHETIC := synthetic-0
VARIANTS := dev-0 dev-1 dev-2 eval-0 eval-1 eval-2

.DEFAULT_GOAL := help
.PHONY: help up down ps gate-dirs test test-core test-run agent-image test-agent test-sandbox test-maven-gate test-escape tool-server test-tool-server maven-allowlist analyzer osv-database targets-golden test-analyzer analyzer-golden verifier test-verifier observer test-characterization characterization-report test-recipes recipes-report keyless-run synthetic-build test-probes test-targets targets targets-check lint-ci secrets-scan hooks agent-lock run-tools osv-fixture test-forge demo demo-stop console test-console console-recording console-screenshots console-video replay shadow test-shadow mcp-image test-mcp mcp-lock test-dashboards dashboards eval

help: ## List the targets
	@grep -hE '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | awk -F':.*## ' '{printf "  %-16s %s\n", $$1, $$2}'

.env:
	sh scripts/gen-env.sh

gate-dirs:
	@mkdir -p .data/maven-gate/tokens .data/maven-gate/log

up: .env gate-dirs ## Start the local infrastructure and wait until every service is healthy
	$(COMPOSE) up -d --wait --wait-timeout 300

down: .env ## Stop the local infrastructure (volumes are kept)
	$(COMPOSE) down

ps: .env ## Show service status
	$(COMPOSE) ps

test: test-core test-mcp test-run test-dashboards test-forge test-console test-agent test-sandbox test-maven-gate test-escape test-tool-server test-analyzer test-probes test-targets test-verifier test-characterization test-recipes test-shadow lint-ci ## Run every test suite and check (no infrastructure needed)

test-core: ## Build and test core with a real PostgreSQL, Kafka and Temporal, and tamper with its audit log
	@mkdir -p "$(M2_DIR)"
	docker build -q --target test -t migra-agent-test $(AGENT_BUILD_ARGS) agent >/dev/null
	for d in audit evidence; do docker run --rm -v "$(CURDIR)/core/$$d:/code:ro" -w /code migra-agent-test \
		sh -c "ruff check --no-cache . && ruff format --no-cache --check . && PYTHONPATH=. python -B -m unittest discover -s tests" || exit 1; done
	sh core/test.sh "$(M2_DIR)"

# Everything that a run needs, except core itself, which make test-core builds.
run-tools: .env gate-dirs analyzer tool-server observer verifier synthetic-build agent-image console
	docker build -q --target test -t migra-mcp-test $(AGENT_BUILD_ARGS) mcp >/dev/null

console: ## Build the console into console/dist, where core finds it
	docker build -q --target dist --output console/dist/console/browser $(CONSOLE_BUILD_ARGS) console

test-console: ## Lint and unit tests of the console, then what a person does with it in a real browser
	docker build -q --target test -t migra-console-test $(CONSOLE_BUILD_ARGS) console >/dev/null
	docker run --rm --network none migra-console-test
	docker build -q --target e2e -t migra-console-e2e $(CONSOLE_BUILD_ARGS) console >/dev/null
	docker run --rm --network none --ipc=host migra-console-e2e

console-screenshots: ## Take the pictures of the README from the recorded run
	docker build -q --target e2e -t migra-console-e2e $(CONSOLE_BUILD_ARGS) console >/dev/null
	mkdir -p docs/images
	docker run --rm --network none --ipc=host --user "$$(id -u):$$(id -g)" -e HOME=/tmp -e MIGRA_SCREENSHOTS=/images \
		-v "$(CURDIR)/docs/images:/images" migra-console-e2e npx playwright test screenshots

console-video: ## Record the video of the README from the recorded run
	docker build -q --target e2e -t migra-console-e2e $(CONSOLE_BUILD_ARGS) console >/dev/null
	mkdir -p docs/images
	docker run --rm --network none --ipc=host --user "$$(id -u):$$(id -g)" -e HOME=/tmp -e MIGRA_VIDEO=/images \
		-v "$(CURDIR)/docs/images:/images" migra-console-e2e npx playwright test video

replay: ## Build the page that walks through a recorded run into console/dist/replay
	docker build -q --target replay --output console/dist/replay $(CONSOLE_BUILD_ARGS) console

console-recording: run-tools osv-fixture ## Record the answers of a real run for the tests of the console (after make test-core)
	OSV_DATABASE_DIR="$(CURDIR)/.data/osv-fixture" MIGRA_RECORD="$(CURDIR)/console/e2e/recorded.json" \
		sh core/run-test.sh $(SYNTHETIC)

test-run: run-tools osv-fixture ## A run of core on the synthetic application: recipes, agent without a key, safety net, gate and pull requests (after make test-core)
	OSV_DATABASE_DIR="$(CURDIR)/.data/osv-fixture" sh core/run-test.sh $(SYNTHETIC)

test-forge: ## Lint and test the evidence report, then show on a real Gitea that Migra cannot merge
	docker build -q --target test -t migra-agent-test $(AGENT_BUILD_ARGS) agent >/dev/null
	docker run --rm -v "$(CURDIR)/forge:/forge:ro" -w /forge migra-agent-test \
		sh -c "ruff check --no-cache . && ruff format --no-cache --check . && PYTHONPATH=. python -B -m unittest discover -s tests"
	sh forge/test.sh

agent-image: ## Build the image that agent/run-agent.sh starts
	docker build -q --target runtime -t $${MIGRA_AGENT_IMAGE:-migra-agent} $(AGENT_BUILD_ARGS) agent >/dev/null

test-agent: ## Lint and test the Python agent, with the real SDK against an API that the test plays
	docker build -q --target test -t migra-agent-test $(AGENT_BUILD_ARGS) agent >/dev/null
	docker run --rm --network none migra-agent-test

test-sandbox: ## Build the sandbox images and run the smoke test for every JDK
	sh sandbox/smoke-test.sh

test-maven-gate: ## Lint and test the Maven gate (allowlist, step tokens, download log)
	docker build -q --target test -t migra-agent-test $(AGENT_BUILD_ARGS) agent >/dev/null
	docker run --rm -v "$(CURDIR)/sandbox:/sandbox:ro" -w /sandbox migra-agent-test \
		sh -c "ruff check --no-cache . && ruff format --no-cache --check ."
	@mkdir -p .data
	$(SANDBOX_PYTHON) -m unittest discover -s tests

test-escape: .env gate-dirs ## Try to break out of the sandbox: network, gate, filesystem, oracle store, limits
	sh sandbox/escape-test.sh

tool-server: ## Build the sandbox tool server and run its unit tests (patches, cheat patterns, build reports)
	@mkdir -p "$(M2_DIR)"
	docker run --rm $(AS_USER) -v "$(CURDIR)/sandbox/tool-server:/workspace" -v "$(M2_DIR):/m2" -w /workspace $(MAVEN_JDK25_IMAGE) \
		mvn -B -ntp -Dmaven.repo.local=/m2 verify

test-tool-server: .env gate-dirs tool-server ## Unit tests, then an MCP session with real builds in the sandbox
	$(GEN) brisa_gen $(GEN_ROOTS) --sets synthetic --variants 1 --profile all
	sh sandbox/tool-server-test.sh .data/targets/$(SYNTHETIC)/app

maven-allowlist: analyzer ## Rebuild sandbox/maven-gate/allowlist.txt from trusted builds (needs network, review the diff)
	@mkdir -p .data
	rm -rf .data/m2-targets .data/m2-probes .data/m2-recipes .data/m2-petclinic .data/m2-jpetstore
	$(GEN) brisa_gen $(GEN_ROOTS) --sets synthetic --variants 1 --profile all
	sh targets/build.sh $(SYNTHETIC)
	sh targets/fetch-oss.sh
	for t in petclinic jpetstore; do \
		sh rewrite-worker/learn-artifacts.sh .data/targets/$$t/app rewrite-worker/golden/$$t/plan.json .data/m2-$$t || exit 1; done
	PROBES_M2="$(CURDIR)/.data/m2-probes" sh targets/probes/run.sh all
	sh rewrite-worker/learn-artifacts.sh .data/targets/$(SYNTHETIC)/app rewrite-worker/golden/dev-0/plan.json .data/m2-recipes
	$(SANDBOX_PYTHON) collect_allowlist.py /data/m2-targets/repository /data/m2-probes /data/m2-recipes /data/m2-petclinic /data/m2-jpetstore > .data/allowlist.txt
	{ echo "# Generated by make maven-allowlist. Do not edit: put additions in allowlist-manual.txt."; \
		cat .data/allowlist.txt; } > sandbox/maven-gate/allowlist.txt

analyzer: ## Build the analyzer of legacy applications and run its unit tests
	@mkdir -p "$(M2_DIR)"
	docker run --rm $(AS_USER) -v "$(CURDIR)/rewrite-worker:/workspace" -v "$(M2_DIR):/m2" -w /workspace $(MAVEN_JDK25_IMAGE) \
		mvn -B -ntp -Dmaven.repo.local=/m2 verify

osv-database: ## Download the current OSV advisories for Maven into .data/osv (needs network)
	@mkdir -p .data/osv/osv-scalibr/Maven
	docker run --rm $(AS_USER) -v "$(CURDIR)/.data/osv/osv-scalibr/Maven:/out" $(MAVEN_JDK25_IMAGE) \
		curl -fsS --retry 3 -o /out/all.zip.part https://osv-vulnerabilities.storage.googleapis.com/Maven/all.zip
	mv .data/osv/osv-scalibr/Maven/all.zip.part .data/osv/osv-scalibr/Maven/all.zip

targets-golden: osv-fixture ## Generate the dev variants, fetch the open source targets and pack the frozen advisories
	$(GEN) brisa_gen $(GEN_ROOTS) --sets dev
	sh targets/fetch-oss.sh

osv-fixture: ## Pack the frozen advisories, so that a test gives the same result on every day
	@mkdir -p .data/osv-fixture
	docker run --rm $(AS_USER) -v "$(CURDIR)/targets/advisories:/advisories:ro" -v "$(CURDIR)/.data/osv-fixture:/out" \
		$(PYTHON_IMAGE) python /advisories/fixture.py pack /advisories/advisories.jsonl /out/osv-scalibr/Maven/all.zip

test-analyzer: analyzer targets-golden ## Analyzer unit tests, then its reports on dev, petclinic and jpetstore against golden files
	sh rewrite-worker/golden-test.sh

analyzer-golden: analyzer targets-golden ## Rewrite rewrite-worker/golden from the current analyzer (review the diff)
	sh rewrite-worker/golden-test.sh --update

verifier: ## Build the verifier (HTTP recording, replay and comparison) and run its unit tests
	@mkdir -p "$(M2_DIR)"
	docker run --rm $(AS_USER) -v "$(CURDIR)/verifier:/workspace" -v "$(M2_DIR):/m2" -w /workspace $(MAVEN_JDK25_IMAGE) \
		mvn -B -ntp -Dmaven.repo.local=/m2 verify

synthetic-build: ## Generate and build the all-traps variant, with network and in the sandbox
	@mkdir -p .data
	$(GEN) brisa_gen $(GEN_ROOTS) --sets synthetic --variants 1 --profile all
	sh targets/build.sh $(SYNTHETIC)

test-verifier: verifier synthetic-build ## Verifier unit tests, then a recording, its replays and two simulated upgrades
	sh verifier/replay-test.sh $(SYNTHETIC)

observer: ## Build the observer, which proposes characterization tests, and run its unit tests on JDK 8
	@mkdir -p "$(M2_DIR)"
	docker run --rm $(AS_USER) -v "$(CURDIR)/observer:/workspace" -v "$(M2_DIR):/m2" -w /workspace $(MAVEN_JDK8_IMAGE) \
		mvn -B -ntp -Dmaven.repo.local=/m2 verify

shadow: verifier ## Build the proxy for shadow traffic and run its unit tests
	docker run --rm $(AS_USER) -v "$(CURDIR):/workspace" -v "$(M2_DIR):/m2" -w /workspace $(MAVEN_JDK25_IMAGE) sh -c \
		"mvn -B -ntp -q -Dmaven.repo.local=/m2 -f verifier/pom.xml install -DskipTests && mvn -B -ntp -Dmaven.repo.local=/m2 -f shadow/pom.xml verify"

test-shadow: .env gate-dirs analyzer shadow synthetic-build ## Shadow traffic: a trap that the recorded scenario misses and the traffic of clients finds
	docker build -q --target test -t migra-agent-test $(AGENT_BUILD_ARGS) agent >/dev/null
	docker run --rm -v "$(CURDIR)/targets/ruff.toml:/ruff.toml:ro" -v "$(CURDIR)/shadow/demo:/code:ro" -w /code migra-agent-test \
		sh -c "ruff check --no-cache --config /ruff.toml . && ruff format --no-cache --config /ruff.toml --check ."
	sh shadow/demo.sh $(SYNTHETIC)

test-characterization: observer verifier synthetic-build ## Observer unit tests, then the filters on one package, with tests that must not get in
	sh verifier/characterize-test.sh $(SYNTHETIC)

characterization-report: observer verifier ## Measure the mutation score of the dev variants before and after the safety net (about 15 minutes)
	@mkdir -p .data
	$(GEN) brisa_gen $(GEN_ROOTS) --sets dev
	sh verifier/characterization-report.sh $(filter dev-%,$(VARIANTS))

test-recipes: .env gate-dirs analyzer tool-server agent-image synthetic-build ## Lint and test the evals, then the OpenRewrite recipes of two steps through the gate
	docker build -q --target test -t migra-agent-test $(AGENT_BUILD_ARGS) agent >/dev/null
	docker run --rm -v "$(CURDIR)/evals:/evals:ro" -v "$(CURDIR)/targets/generator:/generator:ro" -w /evals migra-agent-test \
		sh -c "ruff check --no-cache . && ruff format --no-cache --check . && PYTHONPATH=. python -B -m unittest discover -s tests"
	docker run --rm -v "$(CURDIR)/verifier/scripts:/scripts:ro" -w /scripts migra-agent-test \
		sh -c "ruff check --no-cache . && ruff format --no-cache --check . && PYTHONPATH=. python -B -m unittest discover -s tests"
	sh evals/recipes-test.sh $(SYNTHETIC)

recipes-report: .env gate-dirs analyzer ## Measure ablation A (recipes only) on the dev variants
	@mkdir -p .data evals/reports
	$(GEN) brisa_gen $(GEN_ROOTS) --sets dev
	for v in $(filter dev-%,$(VARIANTS)); do sh targets/build.sh $$v || exit 1; done
	sh evals/recipes-report.sh $(filter dev-%,$(VARIANTS)) > .data/recipes-only-dev.json
	mv .data/recipes-only-dev.json evals/reports/recipes-only-dev.json

keyless-run: .env gate-dirs analyzer tool-server observer verifier osv-database agent-image console ## Let Migra work on the whole plan of dev-0 without a key, and run the hidden oracles on the result (after make test-core)
	@mkdir -p .data/keyless-run evals/reports
	$(GEN) brisa_gen $(GEN_ROOTS) --sets dev
	sh targets/build.sh dev-0
	sh evals/full-run-report.sh dev-0 > .data/keyless-run-dev-0.json
	mv .data/keyless-run-dev-0.json evals/reports/keyless-run-dev-0.json

test-probes: ## Reproduce every trap: legacy side on JDK 8, target side on JDK 25 (throwaway PostgreSQL)
	sh targets/probes/run.sh all

targets: ## Generate the dev (seed 42) and eval (seed 1337) sets into .data/targets, oracles into .data/oracle-store
	@mkdir -p .data
	$(GEN) brisa_gen $(GEN_ROOTS) --sets dev,eval

test-targets: synthetic-build ## Generator tests, build, sandbox build, oracle run and oracle isolation on the all-traps variant
	docker build -q --target test -t migra-agent-test $(AGENT_BUILD_ARGS) agent >/dev/null
	docker run --rm -v "$(CURDIR)/targets:/targets:ro" -w /targets migra-agent-test \
		sh -c "ruff check --no-cache . && ruff format --no-cache --check ."
	@mkdir -p .data
	$(GEN) unittest discover -s tests -t .
	sh targets/oracle-run.sh $(SYNTHETIC)
	sh sandbox/oracle-isolation-test.sh $(SYNTHETIC)

targets-check: targets ## Build every dev and eval variant and run its oracles (counts only)
	for v in $(VARIANTS); do sh targets/build.sh $$v && sh targets/oracle-run.sh $$v --summary-only || exit 1; done

lint-ci: ## Lint the GitHub Actions workflows
	docker run --rm -v "$(CURDIR):/repo" -w /repo $(ACTIONLINT_IMAGE) -color

secrets-scan: ## Scan the full git history for secrets
	docker run --rm -v "$(CURDIR):/repo" -w /repo $(GIT_SAFE) $(GITLEAKS_IMAGE) git --redact --no-banner /repo

hooks: ## Install the git pre-commit hook (gitleaks on staged changes)
	git config core.hooksPath scripts/git-hooks
	@echo "pre-commit hook installed (scripts/git-hooks/pre-commit)"

mcp-image: ## Build the image of the MCP server, which a client such as Claude Code starts (mcp/README.md)
	docker build -q --target runtime -t migra-mcp $(AGENT_BUILD_ARGS) mcp >/dev/null

test-mcp: ## Lint and test the MCP server with the client of the SDK
	docker build -q --target test -t migra-mcp-test $(AGENT_BUILD_ARGS) mcp >/dev/null
	docker run --rm --network none migra-mcp-test

mcp-lock: ## Regenerate mcp/uv.lock after changing mcp/pyproject.toml
	docker build -q --target tooling -t migra-mcp-tooling $(AGENT_BUILD_ARGS) mcp >/dev/null
	docker run --rm -v "$(CURDIR)/mcp:/app" migra-mcp-tooling uv lock

test-dashboards: ## Ask Grafana for every panel on a small database, and check that its account reaches nothing else
	docker build -q --target test -t migra-agent-test $(AGENT_BUILD_ARGS) agent >/dev/null
	docker run --rm -v "$(CURDIR)/core:/core:ro" -w /core/dashboards migra-agent-test sh -c \
		"ruff check --no-cache --config ../evidence/ruff.toml . && ruff format --no-cache --config ../evidence/ruff.toml --check ."
	sh core/dashboards-test.sh

agent-lock: ## Regenerate agent/uv.lock after changing agent/pyproject.toml
	docker build -q --target tooling -t migra-agent-tooling $(AGENT_BUILD_ARGS) agent >/dev/null
	docker run --rm -v "$(CURDIR)/agent:/app" migra-agent-tooling uv lock

demo: test-core run-tools osv-database ## The end-to-end demo without a key. Its console stays at http://127.0.0.1:3003 and its pull requests at http://127.0.0.1:3002
	sh core/demo.sh $(SYNTHETIC)

dashboards: ## Add Grafana to the demo, at http://127.0.0.1:3004/d/migra (after make demo)
	sh core/demo.sh dashboards

demo-stop: ## Remove everything that the demo left running
	sh core/demo.sh stop

eval: .env gate-dirs analyzer tool-server observer verifier osv-database agent-image console ## The whole benchmark on the eval set and the open source targets, compared with evals/reports (some hours, after make test-core)
	$(GEN) brisa_gen $(GEN_ROOTS) --sets eval
	sh targets/fetch-oss.sh
	sh evals/benchmark.sh
