# ADR 0015: A gate of rules over facts, and a log that can be checked from outside

- Status: accepted
- Date: 2026-12-26

## Context

ADR 0002 says that a deterministic gate decides every step. Phase 7 builds that gate and what has to be around it: a run that survives a restart, a record of every decision that a reader can check, and an API that does not let everybody start runs.

The service that decides must not have the means to do damage. The code of the application under migration is not trusted, and Docker gives whoever controls it control over the machine.

## Decision

### The gate

1. The tools return **facts**: names with whole numbers, such as `build.exit_status 0` or `tests.run 67`. Text of a build never reaches the gate, the database or the log.
2. `core/src/main/resources/gate-rules.yaml` has the rules. Each one compares one fact with a number or with another fact, and says what a broken rule leads to: `abort`, `retry`, `escalate` or `flag`. A key that is not known, a missing field or a repeated rule stops the service at the start.
3. The hardest broken rule wins. Without attempts left, `RETRY` becomes `ESCALATE`.
4. **A fact that nobody measured never opens a pull request.** It leads to a person. One case is different: when a build fails, the tests that it did not reach have no numbers, and that is a reason for another attempt.
5. Each decision keeps its facts, the broken rules and the SHA-256 of the file of rules. So anyone can repeat it.

The rules of this phase cover cheats, recipes, build, tests and the goal of the step. "Goal" means that the analyzer does not ask for the step any more (ADR 0014). The replay, the characterization tests, the mutation score, the advisories and the latency are facts of phase 9.

### The run

6. A Temporal workflow keeps the order of the work, and nothing else. Each step starts from the code of the last one that is ready. A step is blocked if a step that it depends on is not ready, and the others go on.
7. Every activity that writes does so once, even when Temporal calls it again: the state of the run says if it was already done.
8. **Core never talks to Docker.** It writes a request into a directory, and `core/step-runner.sh` on the host works on it, the same idea as in ADR 0010. The script checks every value against a pattern before it becomes part of a path. The answer is only facts, and core checks each line.
9. `verifier/measure-step.sh` does the recipes, the build and the count of one attempt. Ablation A uses the same script, so both measure in the same way.
10. If the tools fail twice, or their answer is incomplete, the gate gets no facts, and a person gets the step.

### The audit log

11. `audit_log` in PostgreSQL has one row per event. Its hash is the SHA-256 of the hash before, the number, the time, the actor, the type, the subject and the payload, joined by line breaks. No field may have a line break. All of them are text columns, so another program does not need to know how Java writes a date or a JSON.
12. The row is written in the transaction of the change that it describes. A trigger refuses `UPDATE`, `DELETE` and `TRUNCATE`.
13. `core/audit/verify_audit.py` checks the log. It shares no code with core, uses only the standard library of Python and runs without network. It reports a changed, deleted, inserted or moved entry.
14. A chain cannot show that its end was cut off. So every event in Kafka carries the number and the hash of its audit entry, and the verifier takes such a pair as an argument.

### Events and keys

15. Events go to Kafka through a table that is written in the same transaction (transactional outbox). An event can arrive twice, and each one has an id to notice it. The order inside a run is kept.
16. Callers send an API key in `X-Api-Key`. `VIEWER` reads and `OPERATOR` also starts runs. Core knows only the SHA-256 of each key. The keys have 256 random bits, so a slow hash would add nothing. `scripts/new-api-key.sh` makes them. Without keys nobody gets in, and the name of the key goes to the audit log.

### New dependencies

17. The Temporal SDK 1.42.0 (Apache-2.0) and its test server. The rest are modules that Spring Boot 4.2.1 manages: Spring Security, JDBC, Flyway, the PostgreSQL driver and Spring Kafka. There is no JPA: the service has five tables and no object graph.

## How it is tested

- One test per rule of the shipped file, with attempts left and without. A test fails if the file has a rule that the table of cases does not have. Together they reach the five outcomes.
- The workflow runs in the test server of Temporal, with the real gate.
- `make test-core` starts PostgreSQL, Kafka and Temporal and drives the service over HTTP. Then it changes the audit log as an administrator could: a changed decision, a deleted entry, two entries in another order and a cut end. The verifier has to notice each one.
- `make test-run` starts the service as a user would and lets it work on the synthetic application with real recipes and builds. One step has to be ready, one has to go to a person, and one has to be blocked.

## Limitations

- **An administrator of the database can write the whole log again**, with a new and correct chain. Only a hash that is kept in another place shows it, such as the events in Kafka. Migra does not send them to a place outside the control of the same person.
- The trigger protects against mistakes. The owner of the table can switch it off, and core connects as the owner.
- The gate believes the script on the host. A person who can write into the jobs directory can invent facts.
- The facts about tests come from the reports of Surefire, and the build of the application writes them. Code in that build could write false ones. The checks of the tool server (ADR 0010) and the characterization tests of phase 9 make that harder, and do not make it impossible.
- One step runs at a time, and one step runner works on one directory. Two runners on the same directory are not supported.
- `cheats.blocked` counts the refusals of the whole step, so an agent that tried to cheat once does not get another attempt.
- Keys do not expire, and there is no limit of requests. The service listens on 127.0.0.1 unless `MIGRA_ADDRESS` says something else, and it is not made for an open network.

## Alternatives considered

- **Open Policy Agent for the rules.** It is a language and a service more, for comparisons of whole numbers.
- **Give core the Docker socket.** It saves a script, and it makes every fault of the service a way to the host.
- **Hash the JSON of each entry.** Two programs would have to agree on how to write the same JSON.
- **Debezium instead of the outbox publisher.** It reads the log of the database and needs a Kafka Connect cluster. This service writes a few events per minute.
