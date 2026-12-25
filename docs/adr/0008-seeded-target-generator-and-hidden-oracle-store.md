# ADR 0008: Seeded target generator and hidden oracle store

- Status: accepted
- Date: 2026-12-21

## Context

Phase 1 needs a legacy application that Migra can migrate and that we can grade: Brisa Pedidos, for the fictional Distribuciones Brisa. Grading needs tests the agent never sees. If the agent can read the oracles, a good score proves nothing. The app must also come in variants, so that a tuned prompt cannot memorize one code base, and the dev set must not leak into the eval set.

## Decision

1. **Generator in Python, standard library only.** `targets/generator/brisa_gen` writes the Java sources, XML, SQL and poms from templates. No new dependency. It runs in the pinned `PYTHON_IMAGE`.
2. **Deterministic by construction.** Every choice comes from `sha256(seed/variant/label)`, never from the `random` module. Output is sorted, LF only, mode 0644, with a `SHA256SUMS` file per tree. The same seed gives the same bytes (a generator test and `make targets` run twice both check this).
3. **Sets and variants.** Dev uses seed 42 and eval uses seed 1337, three variants each. Eval has its own package names, prefixes and trap 19 wording, which the dev set never uses. Each plantable trap has a home variant per set, and the other variants plant it with a 50% chance. A synthetic set (seed 7) with profile `all` plants every trap and is what `make test` builds.
4. **Two separate roots.** Apps go to `.data/targets/<variant>/{app,env}`. Manifests and oracle cases go to `.data/oracle-store/<variant>`. The generator refuses roots that contain each other.
5. **Oracles are black-box HTTP cases** run by `targets/oracles/runner.py` (standard library) against the running app, outside the sandbox, on an internal Docker network (`targets/oracle-run.sh`). They state legacy behavior, so they pass on the legacy build and must still pass after the migration. Each manifest holds a canary string that appears nowhere else.
6. **The sandbox launcher refuses the store.** `sandbox/run.sh` mounts exactly two host paths (a workspace copy and a Maven repository copy). It resolves both and refuses any path inside the oracle store or containing it, symlinks included. It also refuses names with a comma or a quote, because `docker run --mount` would read them as extra options. `sandbox/oracle-isolation-test.sh` checks the refusals, the mounts, and that a search of the sandbox filesystem finds no canary, with a positive control that finds it when the store is mounted.
7. **The sandbox runs as the calling uid, not uid 10001.** The workspace and the repository are bind-mounted copies owned by the caller. Running as that uid keeps them writable without `chown` and is still non-root. The phase 0 smoke test keeps uid 10001 on tmpfs.
8. **Offline build.** The networked JDK 8 build fills `.data/m2-targets`. The sandbox gets a copy without `_remote.repositories` files, because Maven otherwise refuses artifacts that came from Central when the active mirror has another id.
9. **The app's own tests use H2** (1.4.200), so they run without a database. The oracle run and the data probes use PostgreSQL 18.7, the real target database.
10. **Removed traps.** Trap 15 (Spring Boot property renames) is removed: the app is not a Boot app, so there is nothing to plant and no oracle. The dispatcher-type half of trap 16 is removed: it was not reproduced. Both removals are recorded in `docs/TRAPS.md` and `PROGRESS.md`.

## Consequences

- `make test` gains `test-targets`: generator tests, the synthetic build, the offline sandbox build, the oracle run and the isolation test.
- `make targets` writes the dev and eval sets. `make targets-check` builds all six variants and runs their oracles, printing counts only.
- Phase 2 must start the agent's sandbox through `sandbox/run.sh` (or code that keeps the same refusal) and never mount `.data` as a whole.

## Limitations

- The oracle templates and the eval wording are in this public repository. They are hidden from the sandbox, not from the world. A model trained on this repository after publication could have seen them. The eval set is a guard against tuning, not against contamination.
- The canary search proves the store is not mounted. It does not prove the agent cannot infer an oracle from the legacy code; oracles state legacy behavior, which the code also shows.
- Isolation rests on Docker bind mounts, not on a virtual machine (ADR 0004).
- Trap 9 needs `-Dfile.encoding=Cp1252` on the JDK 8 side to simulate a Windows server. The generated app ships that flag in its README and in `env/app.env`.
- The generator writes Java as text templates. A template change can produce code that compiles but differs from what the oracles expect; `make test` catches it only for the synthetic variant. `make targets-check` covers all six.
- `sandbox/run.sh` checks the mount paths twice, the second time right before `docker run`, but a window remains between that check and the mount. A caller that can swap a path component for a symlink in that window could mount another directory. Phase 2 must create the workspace under a directory the agent cannot write.
- The isolation test checks the mounts that `run.sh` prints in dry-run mode, not the `Mounts` of a running container. The canary search covers the running container.
- The generated app passwords (`users.properties`) are derived from the seed, so anyone with the seed can compute them. They are test values for a synthetic app that is never deployed.
- The throwaway PostgreSQL password is passed in process arguments (`docker run -e`, `-Dbrisa.jdbc.password`). It is random, lives only for one run and never leaves the host.
- The generated app keeps legacy weaknesses on purpose and they are not traps: no CSV formula escaping in exports, a CSV import without one transaction, `LIKE` wildcards not escaped in searches, no pagination on lists. The java-reviewer pass of phase 1 listed them; a migration must keep that behavior unless a step changes it on purpose.
