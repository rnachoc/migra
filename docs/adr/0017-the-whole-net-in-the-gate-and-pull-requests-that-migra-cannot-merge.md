# ADR 0017: The whole net in the gate, and pull requests that Migra cannot merge

- Status: accepted
- Date: 2026-12-26

## Context

Until phase 8 a green step meant that it compiles, that its tests pass and that the old library is gone. The hidden oracles showed what that is worth: on dev-0, four of the five ready steps had changed the behavior of the application (`PROGRESS.md`, phase 8). The recordings of ADR 0012 and the tests of ADR 0013 can see such a change, but the gate did not ask them.

A step that passes also has to reach a person. ADR 0005 says that this is a pull request with evidence, and that Migra cannot merge it.

## Decision

### The net

1. `verifier/record-net.sh` records the net of a legacy application once, before anything changes: its libraries, its answers and its characterization tests. A hash of the code says if the net is still the one of this code. The net is in `.data`, outside every workspace, so the agent has no path to it.
2. `verifier/check-net.sh` compares one build with it, and only when the build is green and the goal is reached. It takes minutes, and a broken build has nothing to compare.

| Fact | What it counts | Rule | If broken |
|---|---|---|---|
| `replay.different` | recorded requests with another answer | 0 | retry |
| `net.tests_failed` | characterization tests that fail, or that start and never end | 0 | retry |
| `net.tests_lost` | characterization tests that do not compile any more | 0 | flag |
| `net.mutation_score` | how many changes the net of this application notices, in percent | at least 80 | flag |
| `cves.added` | known vulnerabilities that the legacy application does not have | 0 | flag |
| `latency.p95_increase` | how much slower the reads are at the 95th percentile, in percent | at most 10 | flag |
| `latency.p95_increase` | the same | at most 20 | escalate |

3. A check that could not be done gives no fact. The gate then sends the step to a person (ADR 0015).
4. The net is compared with the **legacy** application and not with the step before, so small changes cannot add up without anybody noticing.
5. The next attempt of the agent gets the names of what changed: the request and the part of the answer, or the class of the test. It gets no recorded answer and no test source.
6. Both versions are measured at the same time, on the same machine and with the same requests, and only the relation counts. A difference under one millisecond is noise and counts as none.
7. The advisories of both versions come from the same database, so an old library does not look better because nobody asked again.
8. The repairer got two rules, for what the net found: `empty-strings` keeps the answer of commons-lang 2 for an empty string, and `suffix-patterns` turns the suffixes of Spring MVC on again. Both have an official source and tell the reviewer what they kept. The rule for Joda-Time also changed: it now keeps the exception for a wrong date, because a characterization test noticed that the client would get an error of the server instead of "bad request".

### The pull requests

9. When the gate says `OPEN_PR` or `OPEN_PR_FLAGGED`, the workflow asks for the pull request. Only then the step is ready. If the git host does not answer, a person gets the step and nothing builds on it.
10. `forge/publish.sh` runs on the host. It makes one commit in a container that reads the code and runs nothing of it, pushes the branch `migra/<run>/<step>` and opens the pull request. A pull request goes into the branch of the step before, so a reviewer sees one step at a time.
11. The text of the pull request is the evidence: a table with each check, what the recipes and the agent did, the vulnerabilities that came and went, the warnings of the gate at the top, and what all this does not prove. A program writes it from the files of the attempt. What nobody measured says "not measured". Text of the application or of the agent goes into code spans, so it cannot add a heading, a link or a mention.
12. The git host has two accounts. `maintainer` stands for the person who owns the code. `migra` has a token that can only write repositories. `main` and `migra/**` are protected: only `maintainer` can merge into them. Without the second rule, Migra could merge a step into the branch of the one before.
13. `make test-forge` opens two pull requests on a real Gitea and tries eleven ways around with the token of Migra: to merge, to force or schedule a merge, to change or remove the protection, to become an administrator, to write to `main`. Then `maintainer` merges, which shows that the others failed because of the rights.
14. Passwords and tokens are random, stay in `.data/forge` where only the user can read them, and are never printed. git gets the token from a file and not from an argument.

### The demo

15. `make demo` is the test of a whole run with a git host that stays open. It shows the four ends of a step: two pull requests, one step for a person, one that stops because a recorded agent wrote into the characterization tests, and one that never starts.

## How it is tested

- One case for each new rule of the gate. The workflow is tested with a git host that does not answer.
- The facts and the evidence have unit tests, also for reports that are missing and for text that tries to leave its place.
- `make test-forge` and `make test-run` as described above.

## Limitations

- **The net only sees what it reaches.** The recorded requests and the characterization tests come from programs of this repository, for applications that this repository generates. On another application the mutation score says how much to trust them, and the rule that asks for 80 percent was chosen and not derived.
- A characterization test that does not compile any more is flagged and not repaired. A step that moves many classes to another package will lose many of them, and then the replay carries most of the weight.
- A person cannot accept a change and let the run go on. Spring 5 answers 400 to a wrong date where Spring 4 answered 500, for example. That is better, and the step still goes to a person, and nothing builds on it.
- The latency has one client, one machine and only reads. It shows a big change and says nothing about load.
- The request paths in a pull request come from recordings. An application whose paths have personal data would need a rule that hides them. The recordings of this repository are fictional.
- The administrator of the git host can change every right. `maintainer` is one in the demo.
- A pull request that is merged or closed while the run goes on does not change the run.

## Alternatives considered

- **Compare with the step before.** Faster to explain, and it hides changes that add up.
- **One pull request at the end.** Nobody can review twelve steps at once (principle 6 in `PLAN.md`).
- **Only take the right to merge into `main` away.** The stacked branches would be an open door.
- **Let the agent write the text of the pull request.** The reader could not tell what was measured from what it says.
