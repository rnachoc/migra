# ADR 0021: A benchmark that can be repeated, and what each ablation means without a model

- Status: accepted
- Date: 2026-12-26

## Context

`docs/EVALS.md` defines the metrics and the three ablations, and those definitions do not change here. It leaves open how some of them become a program. Those choices are in this record, because each one moves a number.

## Decision

1. `make eval` measures everything and compares it with the reports in `evals/reports`. A different number fails. `ACCEPT=yes make eval` takes the new reports, and the diff goes through a commit. The date, the commit, the times and the vulnerabilities are printed and not compared: the machine and the advisory database change without us.
2. It needs a clean working copy, so that the commit in a report is the code that made it. A part that ended stays in `.data/benchmark/<commit>`, and a benchmark that stopped goes on from there. A run with a model has a directory of its own, there and in `evals/reports/<model>`, so its numbers never mix with the keyless ones.
3. **Ablation B gets the recipes too.** "Agent alone" means alone with its own opinion: no safety net, no gate, only "make it compile and make the tests pass". Without the recipes, the repairer of the keyless mode would have nothing to repair, and A, B and C would differ in more than one thing. B has the same number of attempts as C. It stops at the first build that works without a failing test, and does not ask if tests are missing or if the step reached its goal.
4. **A trap counts as detected in this way.** The benchmark keeps the first attempt of each step, which is what the recipes alone did. For a step that the gate sent back, it builds that code and runs the oracles on it. The step met a trap if its oracle fails, or if one of its files does not compile. The trap is detected if a rule about the application (`builds`, `tests-pass`, `no-test-lost`, `same-answers`, `same-behavior`) held that attempt back. The report names the step and the rules. If the oracles of all planted traps fail at once, the application as a whole does not work after that attempt. That says nothing about one trap, so none of them counts as met there.
5. A trap that is in the code of a ready step is missed, also if another step detected it before. A trap that no step met is reported as not met. It is not a success.
6. Known vulnerabilities after a run are the ones of its last ready step.
7. The open source targets run A and B. They have no oracles, so their reports have no false greens. C needs a recording of their traffic, and the explorer only knows JSON (ADR 0012).
8. The Maven allowlist also learns from the two open source targets, at their pinned commits. Without that, their steps would fail because of our gate and not because of the migration. Two things had to change for them. PetClinic asks for a release candidate that is not in Maven Central, so `targets/fetch-oss.sh` puts the release with the same number in its place. JPetStore checks the classes of its JDK with a `.signature` file, so the gate lets that type through if its coordinates are in the list.

## Consequences

- The eval set has no golden plan in the repository. Its plans come from the analyzer during the benchmark, so nobody has to look at them before.
- A person can read in the report why a trap counts, and disagree.

## Limitations

- Decision 4 can give credit for luck. If a step meets two traps and a rule fails because of the first one, the second one counts too, although nobody saw it.
- The last sentence of decision 4 was added after the first benchmark, on 2026-12-27. Without it the report said that every planted trap was detected, because one mistake in the step to Spring 5.3 breaks every request. The numbers of the report became lower with it.
- A trap in a file that does not compile for another reason counts as met.
- C runs one variant at a time and A runs three at once, so times of different ablations cannot be compared.
- The open source targets are two, and most of their plan was never tried: 14 of the 19 steps wait for one that did not end. They say little about real code.

## Alternatives considered

- **B without the recipes.** It is closer to "ask an agent to migrate this". It would only say something with a model, and then it can be measured as a fourth ablation.
- **A person decides which traps were detected.** More exact, and nobody could repeat it.
