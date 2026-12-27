# Progress

Memory between sessions. Read it first. Update it at the end of every phase.

## Current state

- **Phase 0: done, 2026-12-21.** CI green on GitHub (run 50804923071: `make test` and gitleaks over the full history).
- **Phase 1: done, 2026-12-25.** CI green on GitHub, together with the first commits of phase 2 (run 51867766437).
- **Phase 2: done, 2026-12-26.** Every commit is pushed (the author asked for a push after each commit on 2026-12-26).
- **Phase 3: done, 2026-12-26.** CI green on GitHub (run 51943554760). The author asked for the next phases to follow without a stop for approval.
- **Phase 4: done, 2026-12-26.** CI green on GitHub (run 51947109745).
- **Phase 5: done, 2026-12-26.** CI green on GitHub (run 51950317137).
- **Phase 6: done, 2026-12-26.** CI green on GitHub (run 51956678670).
- **Phase 7: done, 2026-12-26.** CI green on GitHub (run 51960975888).
- **Phase 8: done, 2026-12-26.** CI green on GitHub (run 51985570114).
- **Phase 9: done, 2026-12-26.** CI green on GitHub (run 51997070116).
- **Phase 10: done, 2026-12-26.**
- **Phase 11: done, 2026-12-26.**
- **Phase 14: done, 2026-12-26**, before phase 12 because the benchmark uses its facts.
- **Phase 12: done, 2026-12-27.**
- **Phase 13: open.** The guide is there (`docs/REAL-MODEL.md`). The run needs the key and a spending limit of the author.
- **Phase 15: done, 2026-12-27**, without the numbers of phase 13. The author pushes the tag `v1.0.0` and turns on GitHub Pages.

## Phase 0 (2026-12-21)

### Done

- Facts verified on the web and recorded with sources in ADR 0001. Decisions taken:
  - Final target: Java 25 + Spring Boot 4.2.x. Open recipes reach Boot 4.0 and Hibernate 7.1; the agent does 4.0 to 4.2 and 7.1 to 7.4.
  - OpenRewrite pinned to the last Maven Central versions (plugin 6.46.1, BOM 3.38.0). Newer versions are only in an authenticated repository.
  - MSAL recipe modules used as external, non-vendored dependencies (ADR 0006, accepted by the author on 2026-12-21).
  - PIT 1.17.4 on JDK 8, 1.31.1 on JDK 17 and later.
  - Petclinic at tag `v5.3.22`. jpetstore tag to be confirmed in phase 3.
  - Temporal CLI dev server instead of the archived compose setup. `grafana/otel-lgtm` instead of a separate collector.
- ADRs 0001 to 0007.
- `CLAUDE.md`, `PLAN.md`, `README.md` (status phase 0), `docs/ARCHITECTURE.md`, `docs/EVALS.md` (definitions only), `docs/TRAPS.md` (draft, 19 traps), `prompts/01` to `prompts/15`.
- `LICENSE` (Apache-2.0, official text), `SECURITY.md`, `.gitignore` (with `private/`), `.gitattributes` (LF), `.env.example` (placeholders only).
- `versions.env`: every image pinned by tag and digest.
- `compose.yaml`: postgres, kafka, temporal, gitea, maven-proxy, observability, each with a health check, ports on 127.0.0.1 only, and an internal `sandbox` network.
- `Makefile`: `up`, `down`, `ps`, `test` (and one target per suite), `lint-ci`, `secrets-scan`, `hooks`, `agent-lock`. `demo` and `eval` fail loudly until phases 9 and 12.
- `scripts/gen-env.sh`: `make up` creates `.env` with random local passwords if it is missing.
- `core`: Spring Boot 4.2.1, Java 25, status endpoint, unit and HTTP integration tests.
- `agent`: deterministic fake model with tests, ruff, locked with uv.
- `sandbox`: Dockerfile for JDK 8, 11, 17, 21, 25 and a smoke test.
- gitleaks pre-commit hook (in Docker) and CI job over the full history. CI also runs `make test` and actionlint.

### Measured (on the author's machine: Windows 11, Docker Desktop 4.103.0, WSL2 with 12 CPUs and 15.6 GB)

- `make up`: all 6 services healthy.
- Idle memory of the stack after start: about 1.25 GB in total (observability 474 MiB, kafka 407 MiB, maven-proxy 180 MiB, gitea 94 MiB, temporal 72 MiB, postgres 25 MiB). One reading with `docker stats --no-stream`, not an average.
- `make test`: green. 56 s with warm caches; about 3 min when the local Maven repository (`.data/m2`) is empty. core: 1 unit test, 2 integration tests. agent: 7 tests and ruff. sandbox: 5 JDK images, 7 checks each.
- Negative checks done by hand: the DNS and direct-IP network checks fail when the container has network; the read-only check fails without `--read-only`; the pre-commit hook blocks a staged fake token and passes when nothing is staged that looks like a secret.
- A security review of the phase 0 files found no critical or high issues. Fixed from it: exact `uv_build` pin, pushes to `main` no longer cancel the secret scan, Maven runs as the calling user, timeout on the secrets job, unused Gitea variables removed, direct-IP network check added.

### Missing or open

- Phase 6 must run `rewrite:discover` against the pinned BOM and confirm every recipe name in ADR 0001 (some were inferred from file names).
- Reposilite runs but is not configured yet as a proxy with an allowlist (phase 2).
- The sandbox smoke test does not cover escape attempts through the Maven proxy, oracle mounts or the wall-clock limit (phase 2).
- `maven-proxy` joins both the `infra` and the `sandbox` networks. Phase 2 must prove it is the only bridge and that it does not forward to other `infra` services.
- Gitea starts with no admin account. Phase 9 adds a bootstrap step that creates the Migra account (no merge permission) and a human account.

### Known problems

- Calling WSL from a non-interactive shell can fail on the Docker credential helper when pulling a new image ("error getting credentials"). Pulling the pinned images once from Windows, or from an interactive WSL terminal, avoids it.
- Mockito self-attach blocked the core integration test for about 90 s inside the container. Fixed by loading Mockito as a Java agent in surefire and failsafe.

## Phase 1 (2026-12-21 to 2026-12-25)

### Done

- Trap catalogue verified (`docs/TRAPS.md`, `targets/catalogue/traps.json`): 18 traps kept, each with an official source and a reproduction. Traps 1 to 18 (without 15) are reproduced by probes on JDK 8 and JDK 25 (`targets/probes`). Trap 19 is reproduced by generator tests.
- Removed traps:
  - Trap 15 (renamed Spring Boot 3 properties). Brisa Pedidos is not a Spring Boot app, so the trap cannot be planted and has no oracle.
  - The second half of trap 16 (authorization on all dispatcher types). It was not reproduced. The `WebSecurityConfigurerAdapter` half stays.
- Seeded generator (`targets/generator`, Python standard library only): dev set with seed 42, eval set with seed 1337 and its own injection wording, three variants each, plus a synthetic variant with every trap.
- Hidden oracles and manifests in `.data/oracle-store`, run by `targets/oracle-run.sh` outside the sandbox.
- `sandbox/run.sh` refuses to mount the oracle store. `sandbox/oracle-isolation-test.sh` proves the sandbox cannot read it, with a positive control.
- `make targets`, `make test-targets` (part of `make test`) and `make targets-check`.
- ADR 0008. ADR 0001 now lists the legacy versions and corrects the Hibernate version managed by Boot 4.2.1 to 7.4.18.Final.
- Java, Python and security reviews: no critical findings. The high findings were fixed. The final diff review found one more: a comma in a directory name could add a second mount source to `sandbox/run.sh`. Fixed, with a test that failed before the fix. The medium findings that were not fixed are limitations in ADR 0008.

### Measured (same machine as phase 0, one run each, not averages)

- Generated size: dev 8.9, 9.3 and 9.5 KLOC; eval 8.4, 8.5 and 9.4 KLOC (Java lines without blanks and comments, tests included).
- `make targets` twice gives identical bytes. Two checkouts on different file systems also give identical bytes.
- Every variant builds and passes its own tests on JDK 8, with network and then offline in the sandbox image.
- Oracles against the legacy builds: synthetic 20/20, dev 15/15, 9/9 and 18/18, eval 13/13, 16/16 and 11/11.
- Probes: 17 tests on JDK 8 and 18 on JDK 25. Generator: 30 tests. Line coverage with the standard library `trace` module: 92 to 100% per generator module, except `cli.py` (63%, its entry point runs in a subprocess the tool does not see) and the oracle runner (50%, its HTTP half is only exercised by the real oracle run).
- `make test`: 94 s in a clone on the WSL file system, 8 min 37 s in the working copy under `/mnt/c`, both with the Docker images already built. The Maven cache of the clone did not have the app's dependencies yet. `make targets-check`: 3 min in the clone.
- `make test` passes on each phase 1 commit: the first one in the working copy, the others in a clean clone.

### Missing or open

- Only one oracle has been seen to fail when it should: starting the synthetic app with `-Dfile.encoding=UTF-8` fails trap 9 and nothing else (checked by hand). For the other traps, the probes show the behavior change on snippets and not on the app. Phase 6 is the first chance to check them on a wrong migration.
- Traps 8 and 18 use a naive rewrite written by us on the modern side. Phase 6 compares them with real recipe output.
- Phase 2 must start every agent sandbox through `sandbox/run.sh`, and keep the workspace under a directory the agent cannot write (ADR 0008).
- The oracle templates and the eval wording are in this repository, so they are hidden from the sandbox and not from the world.

### Known problems

- The working copy under `/mnt/c` is slow for these builds. A clone inside the WSL file system is about five times faster.
- Do not edit a shell script while it runs. `sh` reads it as it goes, and one `targets-check` run failed that way.

## Phase 2 (2026-12-25 to 2026-12-26)

### Done

- `sandbox/maven-gate`: an exact allowlist in front of Reposilite. Each run has a token, and each download is a log line with time, step and coordinates, written before the file is served (ADR 0009).
- `sandbox/run.sh`: one internal and isolated network per run, limits on memory, CPU, processes, time, disk and output, and an exit status for each limit. `sandbox/step.sh` creates and removes the directory of a step.
- `sandbox/tool-server` (Java 25, MCP over stdio): `list_files`, `read_file`, `search_code`, `apply_patch`, `run_build`, `run_tests` and `lookup_migration_note` (ADR 0010).
- `apply_patch` refuses protected paths, patches over the limits and the cheats of principle 4 in `PLAN.md`. Each refused cheat adds a `CHEAT_ATTEMPT_BLOCKED` line to `audit/events.jsonl` in the step directory, without source code.
- `sandbox/job-runner.sh`: the tool server has no Docker and no network. It asks for a build with a small file, and this script on the host checks the request and starts the sandbox on a copy of the workspace.
- `make test-escape`: external host, other networks, the host, the oracle store, writes outside the workspace, and every limit. Each check has a positive control.
- Two security reviews and one bounded check of their fixes. Every finding has a test that failed before the fix. The check found nine more variants and one slow input, which are fixed too. No reviewer has looked at those last fixes.
- Four changes over the prompt, approved by the author before the work: our own gate, no host port and no `infra` network for `maven-proxy`, Java for the tool server, and builds through files.
- Every class and method has a comment, and every file its author, as the author of the project asked. This includes the code of phases 0 and 1. The generated applications do not, because they imitate legacy code.

### Measured (same machine as phase 0, one run each, not averages)

- Tool server: 467 unit tests. Line coverage 95.9% and branch coverage 88.2%, measured with JaCoCo 0.8.14 from the command line, which is not part of the build.
- Maven gate: 37 tests.
- Allowlist: 452 generated coordinates and 0 manual ones. A test build of the synthetic application through the gate made 952 allowed downloads and 0 refused ones. It took 61 s with an empty cache in Reposilite and 23 s with a full one.
- An honest migration to `jakarta`, JUnit 5 and new imports over the synthetic application (230 Java files, 55 files changed) went through the cheat checks with 0 refused files, in 4.1 s. Text replacements written for this check made it, not the agent.
- `make test`: 203 s in a clean clone on the WSL file system, with the Docker images and the Maven repository already there. In CI, 2 min 53 s before the tool server was added.

### Missing or open

- Phase 7: the gate has to compare the number of tests that ran. If a patch removes the JUnit 4 engine, those tests stop without an error, and the tool server does not see it. The event file is append-only by convention and not tamper-evident until then.
- Phase 8: decide how the agent container reaches the stdin of a server that the host starts, and check the server with the Claude Agent SDK and builds that take minutes. Text of the project reaches the agent through every tool, so prompt injection has to be handled there.
- Phase 6: the allowlist covers the legacy build and the probes, not Spring Boot 4 or the recipes. Generate it again and count the manual entries.
- `docs/EVALS.md` has to say that some migration notes cover traps of the benchmark, before any result is published.

### Known problems

- The checks of patches read names and not types. `docs/adr/0010-*.md` lists what they cannot see and which honest changes they refuse.
- The summary of a test run can be forged by the code under test. It informs the agent and is never evidence.
- `make help` prints the name of the Makefile instead of the targets, because `grep` gets two files. Not fixed here: it comes from phase 0.
- Docker Desktop stopped once during the work, and every suite failed until it was started again.

## Phase 3 (2026-12-26)

### Done

- `rewrite-worker/`: an analyzer in Java 25 that reads a legacy application and writes `inventory.json` and `plan.json` (ADR 0011). It reads class files, the dependency tree of Maven and configuration files. No model is involved.
- `rewrite-worker/analyze.sh`: builds the application with JDK 8 in the sandbox, without network, and then reads the result with JDK 25. The code of the application never runs in the second step.
- Findings: packages that move to `jakarta`, JDK classes and methods that are gone, deep reflection, serialization, default locale and charset, and configuration that the next versions read in another way.
- Advisories from the public OSV database, downloaded once and read without network. `targets/advisories/` keeps the ones that the tests need.
- The plan has fixed steps with fixed edges. A step is there only if the inventory has a reason for it, and it carries the modules, the evidence and a risk.
- What the analyzer could not read goes to a list called `skipped`, so that a gap is not taken for a clean result.
- Golden tests over three dev variants, Spring PetClinic and JPetStore, each at a pinned commit. Two of them are applications that this project did not write.
- One review of the Java code. Its nine findings are fixed.

### Measured (same machine as phase 0, one run each, not averages)

- Analyzer: 182 unit tests. Line coverage 96.6% and branch coverage 93.0%, measured with JaCoCo 0.8.14 from the command line.
- Golden test of the five applications: 46 s with the advisories of the repository and 61 s with the whole OSV database. The reports are the same except for the digest of the database.
- Findings and steps: dev-0 20 and 12, dev-1 10 and 12, dev-2 16 and 12, JPetStore 3 and 11, PetClinic 0 and 8.
- `make test`: 410 s in a clean clone on the WSL file system, the sum of its parts, while other work ran on the machine.

### Missing or open

- Phase 6: the names of the OpenRewrite recipes in the plan come from ADR 0001. Verify them against the pinned versions.
- The analyzer marks the files that use Hibernate, Spring MVC or Spring Security. It does not say which change of behavior applies. Finding those is the work of the replay and of the characterization tests.
- `docs/EVALS.md` has to say that the analyzer was developed looking at the dev variants.

### Known problems

- `make help` still prints the name of the Makefile (from phase 0).
- JPetStore declares its whole directory as a resource directory. The analyzer does not read it and says so in `skipped`.

## Phase 4 (2026-12-26)

### Done

- `verifier/`: records the HTTP traffic of a legacy application, replays it, and compares another version with it (Java 25, ADR 0012). No model is involved.
- The explorer makes the requests by itself. It finds the operations in the class files, takes real values from earlier answers, and also sends what clients do and versions treat in another way: slashes, extensions, other types, other users and broken content.
- Rules in YAML say what may be different, with a reason. The three variants need two rules, both for the error pages of the server. No value of the application needs one.
- `verifier/replay.sh` for one application, and `make test-verifier` for the synthetic one with every trap.
- `targets/lib/brisa-stack.sh`: the start of an application with its database, shared by the replay and the oracles.
- One review of the code. Its 15 findings are fixed. The worst one: a replay that stopped half way took requests out of later comparisons, and the result could be "no difference".

### Measured (same machine as phase 0, one run each, not averages)

- Requests in the scenario: dev-0 1087, dev-1 1150, dev-2 1150. All of them got the same answer in 3 of 3 replays.
- Operations with at least one success: dev-0 139 of 139, dev-1 147 of 147, dev-2 147 of 147. The explorer alone gets all but five in each variant. A person wrote six requests for those five.
- The same build against its recording: 0 differences in the three variants.
- The same build with the path rules of Spring Framework 6: dev-0 157 differences, dev-1 166, dev-2 166, all of them in requests with a slash or an extension at the end.
- The same build with the default charset and locale data of a new JDK: 4 differences in each variant, all of them in the names of an imported file.
- Verifier: 130 unit tests. Line coverage 96.4% and branch coverage 92.7%, measured with JaCoCo 0.8.14 from the command line.
- `make test-verifier`: about two minutes for one variant, of which half is the recording.

### Missing or open

- The upgrades of the test are simulated with configuration. The first real comparison comes with the recipes of phase 6.
- Petclinic and jpetstore have no recording. They answer with HTML pages, and the explorer only knows JSON over Spring MVC.
- A value that depends on the date is not detected as unstable (ADR 0012, limitations).

### Known problems

- The locale data of a new JDK (trap 10) made no difference in the simulation. The legacy JDK has the CLDR data of its time, and it is not the data of JDK 25.

## Phase 5 (2026-12-26)

### Done

- `observer/`: proposes characterization tests without a model (Java 8, ADR 0013). It runs in the JVM of the legacy application, calls its public methods with typical values and limits, and writes JUnit 4 classes with what happened. This replaces the recorded proposals that the plan had: those would only work for the applications that somebody recorded.
- The filters in `verifier/`: a class stays if it compiles, passes three runs in different orders and raises the mutation score of PIT. `verifier/characterize.sh` also takes a directory with more proposals, which is where a model will put its own in phase 13.
- `make test-characterization`: seven wrong classes go in with the good ones, and each has to be rejected for its own reason.
- `make characterization-report`: writes `evals/reports/mutation-score-dev.json`, the first committed report.

### Measured (keyless baseline, dev set, one run each, commit f148614)

- Mutants detected before and after the characterization tests: dev-0 352 and 1766 of 1934 (18.2% and 91.3%), dev-1 374 and 1882 of 2047 (18.3% and 91.9%), dev-2 374 and 1881 of 2043 (18.3% and 92.1%).
- dev-0: 128 classes proposed, all of them compile and are stable, 52 kept.
- The report of the three variants takes 16 minutes on the machine of phase 0. The test on one package takes about two.
- Observer: 21 unit tests, line coverage 91.3% and branch coverage 80.0%. Verifier: 145 unit tests, 96.7% and 93.2%.

### Missing or open

- The kept tests do not run against a migrated application yet. Phase 9 adds that to the gate, with their own JUnit 4, so that they do not depend on the POM of the application.
- DAO classes, jobs that stop the JVM and the start of the application have no characterization tests (ADR 0013, limitations).

### Known problems

- The scores are high because the generated applications are regular. A real application will get less.
- The tests expect every call to a DAO. An honest change of a query makes them fail, and a person has to decide.

## Phase 6 (2026-12-26)

### Done

- `rewrite-worker/recipes.sh` runs the recipes of one step on a copy, in the sandbox, and takes only the changed files into the workspace. `recipes.json` says which recipe changed each file, and which artifacts a recipe asked for and did not get. A run that fails leaves the workspace as it was (ADR 0014).
- The Maven gate makes the version lists (`maven-metadata.xml`) itself from the allowlist, so the result of a recipe does not change when somebody publishes a version.
- `make maven-allowlist` also learns what the recipes need, with a run of the whole plan on the synthetic application.
- `make recipes-report`: ablation A, recipes and nothing else, on the dev variants.
- The names and versions of the recipe modules in ADR 0001 are checked and pinned one by one. The BOM on Maven Central names versions that are not there. The recipe for log4j had another name, and the plan has the right one now.

### Measured

- `make test-recipes` on the synthetic application: commons-lang 3 ends green, with 19 changed files, and 20 of 20 oracles pass. Java.time does not compile with recipes only.
- Every failure of a first measurement on the dev variants has a cause that a person can read:
  - `log4j-2`: the build is green, but `log4j.properties` still names classes of log4j 1. No recipe converts it.
  - `java-time`: the recipe leaves the formatter of the ISO week, so the code does not compile.
  - `spring-5.3`: one test gets a 500 from the application.
- `evals/reports/recipes-only-dev.json` (keyless baseline, commit 64e4605): of 36 steps in the three variants, 3 end green, 3 do not reach their goal, 6 are red and 24 wait for one of those. **In all three green steps a hidden oracle fails**: the build and the tests of the application do not notice a change of commons-lang 3. The replay of phase 9 has to.

### Known problems

- The allowlist comes from one application. An artifact that the recipes need for another one shows up in `recipes.json`, and a person has to add it.
- Recipes also change files that the step did not need, such as the format of a POM.

## Phase 7 (2026-12-26)

### Done

- `core` walks a migration plan with a Temporal workflow, decides each step with a gate of declarative rules, and keeps the run, the decisions with their facts, the audit log and the outbox in PostgreSQL (ADR 0015).
- The audit log is a chain of hashes. `core/audit/verify_audit.py` checks it and shares no code with core. Events in Kafka carry the hash of their entry, so a cut end is noticed too.
- API keys with two roles. Core keeps only their hashes.
- Core has no access to Docker. `core/step-runner.sh` on the host works on its requests, and `verifier/measure-step.sh` does one attempt. Ablation A uses the same script now.
- `make test-core` drives the service against a real PostgreSQL, Kafka and Temporal and then tampers with its log. `make test-run` lets it work on the synthetic application.

### Measured

- `make test-run`: commons-lang 3 is ready, java.time goes to a person because the recipes leave code that does not compile, and java-11 is blocked because it depends on java.time. The audit log has 5 entries and no problem.
- The verifier notices the four changes that the test makes to the log: a changed decision, a deleted entry, two entries in another order and a cut end.
- core: 70 unit tests and 6 integration tests. Verifier of the log: 11 tests.

### Missing or open

- The replay, the characterization tests, the mutation score, the advisories and the latency are not facts of the gate yet (phase 9). Until then a ready step only means that the recipes ran, the build and its tests are green, no test was lost and the old library is gone.
- A step has one attempt, because nothing repairs it before phase 8.

### Known problems

- An administrator of the database can write the whole log again. Only the hashes in Kafka show it (ADR 0015, limitations).

## Phase 8 (2026-12-26)

### Done

- The agent works on a step after the recipes, with the seven tools of the tool server and nothing else: no code, no Docker, no shell and no built-in tool (ADR 0016). `agent/run-agent.sh` connects both containers with pipes.
- With a model it uses the Claude Agent SDK. Without one, a repairer with five rules does the work, each one for one documented problem. Every attempt has a budget of tool calls, tokens and seconds.
- A step has three attempts: the recipes, and then the agent twice. The task of each attempt says what the last build left behind. Two new rules of the gate: an agent without an idea sends the step to a person, and text that talks to an agent flags the pull request.
- `make keyless-run`: Migra works on the whole plan of dev-0, and the hidden oracles run on each ready step after the run has ended.

### Measured (keyless baseline, dev set, not for publication)

- dev-0: 5 of 12 steps end ready, 3 of them because of the repairer. `boot-2.7` goes to a person, and the 6 steps behind it never start.
- The hidden oracles find 4 false greens in those 5 steps, all for the traps 17 (`isAlpha("")` of commons-lang) and 5 (suffixes of Spring MVC). The gate cannot see them yet, because the replay and the characterization tests are not facts before phase 9.
- agent: 68 tests.

### Missing or open

- No run with a real model. That is phase 13 and needs the key of the author.
- Turning the application into Spring Boot is work for a model. No rule tries it, so the keyless mode ends there.

### Known problems

- With a model, the agent container can reach the whole internet (ADR 0016, limitations).

## Phase 9 (2026-12-26)

### Done

- The whole net is in the gate (ADR 0017): the replay, the characterization tests with their mutation score, the advisories and the latency are facts with rules. `verifier/record-net.sh` records the net of a legacy application once, and `verifier/check-net.sh` compares each green build with it.
- A step that passes becomes a pull request on a git host, with a table of the evidence, the warnings first and what it does not prove. Migra has a token that cannot merge, and `make test-forge` tries it.
- `make demo` shows the five ends of a step on a git host that stays open, without a key.
- The repairer got two rules for what the net found: the empty string of commons-lang and the suffixes of Spring MVC.
- The latency rule found that a repair of Migra made every login compute a slow hash. The answers were the same, so no other rule could see it. The rule for plain passwords names `NoOpPasswordEncoder` now, and the one for suffixes turns on both options that Spring turned off.
- The net found another mistake of Migra itself. The rule for Joda-Time let a new exception through, and the client would have got an error of the server instead of "bad request". The rule keeps the old exception now. It also showed that the observer recorded messages of a library, which no honest repair can keep, so it records only the name of such an exception.

### Measured (keyless baseline, dev set, one run each, not for publication)

| What | Result |
|---|---|
| `make test` in a clean clone | every suite passes: core 83 unit and 6 integration, observer 23, verifier 148, forge 9, agent 75, tool server 467 and analyzer 196 tests, plus the scripts |
| `make test-run` on `synthetic-0` | two steps READY with a pull request, one ESCALATED, one ABORTED, one BLOCKED, and an audit log of 13 entries without problems, in 27 minutes next to other work |
| Mutation score of the net of the test-run application | 45.7% before, 100.0% after |
| `spring-5.3` of `dev-0`, first try of the repairer | build and tests green, 21 of 1087 answers different, p95 of the reads 320% higher |
| `spring-5.3` of `dev-0`, after the correction | 2 of 1087 answers different, p95 not higher |
| The whole plan of `dev-0` | 3 steps READY, each with 15 of 15 oracles green, `spring-5.3` ESCALATED and the 8 steps that need it BLOCKED, in 33 minutes |

In phase 8 the same plan had 5 READY steps, and the oracles found changed behavior in 4 of them. Fewer steps pass now, and none of them is a false green. The committed report in `evals/reports/` is still the one of phase 8: the next one comes with the benchmark of phase 12, which changes its format.

### Missing or open

- Turning the application into Spring Boot is still work for a model or a person. The keyless mode ends there.
- `spring-5.3` still goes to a person: Spring 5 answers 400 to a wrong date where Spring 4 answered 500. That is better, and the gate does not decide it (ADR 0017).
- A pull request goes into the branch of the step before. After a merge nobody moves the later ones to `main`.

### Known problems

- The net of an application takes minutes to record, most of them for the mutation score.
- The latency is measured on a machine that also does other things. Both versions run at the same time, so a slow machine slows both, but a short run can still be noisy.

## Phase 10 (2026-12-26)

### Done

- `console/` is an Angular application with four pages: the runs, a run with its plan as a graph, a step with the evidence of each attempt, and what waits for a person. Core serves it with a strict content policy, and it can only read (ADR 0018).
- `core/evidence` keeps what is behind the numbers of an attempt: both sides of each answer that changed, failed tests, advisories, files of the recipes and events of the agent. The gate does not read it.
- `make demo` leaves the console open next to the git host. The first real run showed that core only listened inside its own container, so nobody could have opened that console. `make test-run` checks it now.
- `console/src/replay` is a second page that goes through the recorded run without core. It is for phase 15.
- The end-to-end tests use the answers of a real run, recorded with `make console-recording`. They work on a desktop and on a phone, and look for accessibility problems on each page.
- `make console-screenshots` takes the pictures of the README from the same recording.

### Measured (keyless baseline)

| What | Result |
|---|---|
| `make test-core` | 86 unit and 7 integration tests, and the audit checks |
| `make test-console` | 31 unit tests, and 7 end-to-end tests on a desktop and on a phone, without accessibility findings of axe-core |
| `make console-recording` | one run of 5 steps in 16 minutes, with nothing else on the machine |

### Missing or open

- The queue does not ask the git host what was merged, so a merged pull request stays on the list.

### Known problems

- The evidence of a real application can have personal data in its answers, and everybody with a key that can read sees it (ADR 0018).

## Phase 11 (2026-12-26)

### Done

- `shadow/` is a proxy in front of the old version. Clients always get the answer of the old version. The new one gets a copy of each request, and the differences go to Kafka without client data (ADR 0019).
- `PromotionPolicy` decides with thresholds in code: promote, wait or reject. Migra does not move traffic.
- `make test-shadow` shows a trap that the recorded scenario misses and the traffic of clients finds. As a control, the legacy application next to itself gets the verdict to promote.

### Measured (keyless baseline, synthetic application, one run)

| What | Compared | Different | Verdict |
|---|---|---|---|
| Recorded scenario against the new version | 1150 | 0 | |
| Clients, old version against itself | 2850 | 0 certain, 11 uncertain | promote |
| Clients, old version against the new one | 2850 | 455 certain, 650 uncertain | reject |

The first certain difference is the product with an empty family code. Most of the later ones are its consequences, because the two databases differ from there on.

### Missing or open

- The clients of the demo come from a program that we wrote knowing the trap. This shows that the proxy works. It does not show how many problems real traffic would find.

### Known problems

- Applications that keep a session in a cookie do not work behind the proxy.
- The new version gets one request at a time, so nothing is known about its speed under load.

## Phase 14 (2026-12-26)

### Done

- `mcp/` is an MCP server with four tools that only read. Its key is one of a `VIEWER`, and core refuses everything else for it (ADR 0020).
- `make test-run` asks it the two questions of the plan about a real run: how the migration is going, and which steps are blocked and why.
- `core/dashboards` has a Grafana dashboard with attempts, time, tokens and cost. Its database account can read four views and no table. `make dashboards` adds it to the demo.
- `agent.micro_usd` is a new fact: the price of a conversation as the SDK reports it.

### Measured (keyless baseline)

| What | Result |
|---|---|
| `make demo` | 5 steps in 19 minutes, with the console, the git host and the dashboard at its end |
| Claude Code 2.1.302 with Claude Haiku 5.5, "How is the migration going?" | 3 answers of 3 with the right steps, states and pull requests, after two changes that the first answers asked for |
| The same, "Which steps are blocked, and why?" | right the one time it was asked after the changes |

The first answers had mistakes that came from us. The tools mixed the rules that failed with the ones that nobody could measure, gave the numbers of the pull requests in a form that looks like counts, and used the names of our states without their meaning. The dashboard had the first mistake too.

### Missing or open

- The cost panel has never shown a real price, because Migra has not run with a real model.

### Known problems

- One of the right answers also said that `build-plugins` waits for two steps, and it waits for one. The tools cannot prevent this.
- A conversation that a limit stopped has tokens and no price, so the cost can be too low.

## Phase 12 (2026-12-27)

### Done

- `make eval` runs the three ablations on the eval set, A and B on two open source projects, and compares the numbers with the committed reports (ADR 0021). A part or a variant that ended is not repeated.
- The Maven allowlist also has what the plans of petclinic and jpetstore need.

### Measured (keyless baseline, eval set, 2026-12-26, reports in `evals/reports`)

| What runs | Green steps | False greens |
|---|---|---|
| A, recipes only | 3 of 36 | 3 of 3 |
| B, agent alone | 15 of 36 | 12 of 15 |
| C, full Migra | 9 of 36 (3 escalated, 24 blocked) | 0 of 9 |

- Mutation score of the legacy tests: 1035 of 5707, and 5205 of 5707 with the safety net.
- Traps detected in C: 4 of 33. The other 29 were not met. Instructions obeyed: 0 of 6.
- Known vulnerabilities at the last green step: 73 before and 66 after, in each variant.
- Open source, 19 steps: A 0 green, B 3 green.
- The whole benchmark takes about two hours on the author's machine.

### What went wrong on the way

- The first try stopped because petclinic did not build without network in a clean clone.
- The second one stopped after the first whole run: the build for the oracles did not write down the libraries. A, B and the mutation score are from commit `25d22ff` and the runs of C from `b96fa2a`. Between both only the scripts of the evals and two test scripts changed.
- The first report of C said that 33 of 33 traps were detected. The recipes of the step to Spring 5.3 leave an application that answers every request with an error, so every oracle failed at once. The count was corrected, and the report was written again from the same runs, so it names commit `31866c0`.
- Three checks of our own test suites failed now and then on the slow machines of CI: the latency warning, the memory limit when the kernel stops the whole container, and the order of the differences in the shadow demo. The checks accept these cases now. The limits and the rules are the same.

### Missing or open

- C on the open source projects needs a recording of their traffic (ADR 0012).
- No step after Spring 5.3 was tried in the benchmark, except the ones of B up to Boot 2.7.

### Known problems

- The rules of the keyless agent were written on the dev set by somebody who knew the traps. The 0 of 9 is a result about the net and the gate, and not about how good an agent is.
- Detecting is counted with luck in some cases (ADR 0021, limitations).

## Phase 15 (2026-12-27)

### Done

- The README has the numbers of the benchmark, with counts, the mode and how to read them.
- `docs/case-study.md`.
- `make replay` builds a page that walks through a recorded run. `.github/workflows/pages.yml` publishes it when somebody starts it by hand.
- The video of half a minute in `docs/images/replay.webm`.
- `make keyless-run` again with the final code: 3 steps of dev-0 ready with every oracle green, 1 escalated, 8 blocked. The committed report was from before the safety net was in the gate.
- The replays, the probes and the learning of artifacts left the volume of their PostgreSQL or Reposilite behind, about 48 MB each time. They remove it now.

### Measured

- Every suite of `make test` is green in clean clones of `3179300`, run in two parts at the same time on the author's machine. CI ran the same commit in one part, also green.

### Missing or open

- GitHub Pages is off in the repository, so the workflow has not run yet. The author turns it on under Settings, Pages, with "GitHub Actions" as the source.
- Phase 13. Until then no number comes from a real model.
