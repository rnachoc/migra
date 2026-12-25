# Migra. Docker and make are the only prerequisites (ADR 0003).
# On Windows run make from WSL2. Pinned images come from versions.env (ADR 0001).

SHELL := /bin/sh
include versions.env
export

COMPOSE := docker compose --env-file versions.env --env-file .env
# Maven runs as the calling user, so build output is never owned by root. Local repository in .data/ (ignored).
M2_DIR := $(CURDIR)/.data/m2
AS_USER := --user $(shell id -u):$(shell id -g) -e HOME=/tmp
# Lets git inside tool containers read a repo owned by another uid (bind mount).
GIT_SAFE := -e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e GIT_CONFIG_VALUE_0=/repo
AGENT_BUILD_ARGS := --build-arg PYTHON_IMAGE=$(PYTHON_IMAGE) --build-arg UV_IMAGE=$(UV_IMAGE)
# The generator is Python standard library only; it reads the repo and writes only under .data/.
GEN := docker run --rm $(AS_USER) -e PYTHONDONTWRITEBYTECODE=1 -v "$(CURDIR):/repo:ro" -v "$(CURDIR)/.data:/data" \
	-w /repo/targets/generator $(PYTHON_IMAGE) python -m
GEN_ROOTS := --targets /data/targets --oracles /data/oracle-store
SYNTHETIC := synthetic-0
VARIANTS := dev-0 dev-1 dev-2 eval-0 eval-1 eval-2

.DEFAULT_GOAL := help
.PHONY: help up down ps test test-core test-agent test-sandbox test-probes test-targets targets targets-check lint-ci secrets-scan hooks agent-lock demo eval

help: ## List the targets
	@grep -E '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | awk -F':.*## ' '{printf "  %-14s %s\n", $$1, $$2}'

.env:
	sh scripts/gen-env.sh

up: .env ## Start the local infrastructure and wait until every service is healthy
	$(COMPOSE) up -d --wait --wait-timeout 300

down: .env ## Stop the local infrastructure (volumes are kept)
	$(COMPOSE) down

ps: .env ## Show service status
	$(COMPOSE) ps

test: test-core test-agent test-sandbox test-probes test-targets lint-ci ## Run every test suite and check (no infrastructure needed)

test-core: ## Build and test core (Java 25, Spring Boot)
	@mkdir -p "$(M2_DIR)"
	docker run --rm $(AS_USER) -v "$(CURDIR)/core:/workspace" -v "$(M2_DIR):/m2" -w /workspace \
		$(MAVEN_JDK25_IMAGE) mvn -B -ntp -Dmaven.repo.local=/m2 verify

test-agent: ## Lint and test the Python agent
	docker build -q --target test -t migra-agent-test $(AGENT_BUILD_ARGS) agent >/dev/null
	docker run --rm migra-agent-test

test-sandbox: ## Build the sandbox images and run the smoke test for every JDK
	sh sandbox/smoke-test.sh

test-probes: ## Reproduce every trap: legacy side on JDK 8, target side on JDK 25 (throwaway PostgreSQL)
	sh targets/probes/run.sh all

targets: ## Generate the dev (seed 42) and eval (seed 1337) sets into .data/targets, oracles into .data/oracle-store
	@mkdir -p .data
	$(GEN) brisa_gen $(GEN_ROOTS) --sets dev,eval

test-targets: ## Generator tests, then build, sandbox build, oracle run and oracle isolation on the all-traps variant
	docker build -q --target test -t migra-agent-test $(AGENT_BUILD_ARGS) agent >/dev/null
	docker run --rm -v "$(CURDIR)/targets:/targets:ro" -w /targets migra-agent-test \
		sh -c "ruff check --no-cache . && ruff format --no-cache --check ."
	@mkdir -p .data
	$(GEN) unittest discover -s tests -t .
	$(GEN) brisa_gen $(GEN_ROOTS) --sets synthetic --variants 1 --profile all
	sh targets/build.sh $(SYNTHETIC)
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

agent-lock: ## Regenerate agent/uv.lock after changing agent/pyproject.toml
	docker build -q --target tooling -t migra-agent-tooling $(AGENT_BUILD_ARGS) agent >/dev/null
	docker run --rm -v "$(CURDIR)/agent:/app" migra-agent-tooling uv lock

demo: ## End-to-end demo run (phase 9)
	@echo "make demo: not implemented until phase 9 (see PLAN.md)" >&2; exit 1

eval: ## Benchmark and ablations (phase 12)
	@echo "make eval: not implemented until phase 12 (see PLAN.md)" >&2; exit 1
