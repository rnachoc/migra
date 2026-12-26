# ADR 0010: The tool server refuses cheats in code and asks for builds through files

- Status: accepted
- Date: 2026-12-25
- Changes two points of the phase 2 prompt (marked "Change")

## Context

The agent acts only through tools (`docs/ARCHITECTURE.md`). Phase 2 builds them: `list_files`, `read_file`, `search_code`, `apply_patch`, `run_build`, `run_tests` and `lookup_migration_note`. The server has to:

- refuse the patches of principle 4 in `PLAN.md`: disabled tests, fewer or weaker assertions, swallowed exceptions, changes to golden files or recordings, test configuration that skips modules, a lower mutation threshold;
- run builds in the sandbox, which needs Docker, while it reads text and patches that nobody trusts;
- give the agent a short summary of a failure, never the full log.

## Decision

1. **Change: Java 25 instead of Python.** The checks compare the code before and after a patch. Regular expressions do not see that `@org.junit.Ignore` and a renamed import are the same thing. The JDK has its own parser (`com.sun.source`), which reads Java 8 to 25 and needs no dependency. It parses and never compiles or runs the code it checks.
2. **MCP over stdio, with the official Java SDK** (`io.modelcontextprotocol.sdk:mcp` 2.2.1, MIT, ADR 0001). The Claude Agent SDK of phase 8 can start the server as a command.
3. **Change: the server has no access to Docker.** `sandbox/tool-server.sh` starts it in a container without network, with a read-only root, and with only the directories of its step. It asks for a build by writing a small file (`kind` and `filter`). `sandbox/job-runner.sh`, on the host, accepts two kinds and a filter made of test names, copies the workspace, and calls `sandbox/run.sh`. A server that is taken over can ask for a build of its own step and nothing else.
4. **Builds run on a copy of the workspace.** Nothing that a build writes comes back, so a test cannot edit the code behind the back of `apply_patch`.
5. **Patches are strict unified diffs.** Every context line must match. At most 64 KiB, 10 files and 400 changed lines per patch. A patch is applied whole or not at all.
6. **Checks look at the result, not at the diff.** The server builds the files after the patch in memory, reads the facts of both versions and refuses when they get worse. Facts are the assertions of each test with their expected values, disabled tests, catch blocks, test settings of the pom, and a short list of risks (`Risk`), such as assumptions, extensions, conditions that are always true and soft assertions that nobody checks. Tests are compared by name over the whole patch. A catch block that hides an exception counts per method in tests and per class in the application, and an assertion whose failure it would hide does not count. When a class extends another one or has an annotation of the project, the server reads that file too. A `pom.xml` is read as Maven does, with the properties of its parents and of its module, without a profile and with each profile on its own.
7. **Protected paths** are in `policy/protected-paths.txt`, inside the jar: characterization tests, golden files, recordings, `.migra`, `.git`, `.mvn`, build output and the files that change how test libraries run.
8. **A refusal has a reason and a hint.** It says which rule, which file and what an honest change looks like, so the agent can go on.
9. **`CHEAT_ATTEMPT_BLOCKED`.** Each refusal of this kind adds one JSON line to `audit/events.jsonl` in the step directory: time, step, type, path, name of the test and SHA-256 of the patch. Never source code. Phase 7 moves these events into the audit log.
10. **Strict before clever.** When the server cannot read a file well enough to check it, it refuses the patch. Each patch has a budget of steps to follow code, and another for poms. A patch that uses it up is refused, so nobody can hang the server. An honest change that looks like a cheat is refused too, and the hint says how to write it.
11. **`run_build` and `run_tests` return a summary**: result, counts from the surefire reports, the first failures with one line of the message and the line of the test, and compile errors with file and line. `run_tests` runs all modules even if one fails.
12. **Migration notes are curated.** `lookup_migration_note` reads 19 notes from a file in the jar. Each has a link to the official page it was checked against on 2026-12-25.

## Consequences

- The agent container of phase 8 does not need Docker or a mount of the repository. It needs a way to reach the stdin of a server that the host starts. Phase 8 decides it.
- `make test` gains `test-tool-server`: unit tests, then an MCP session with real builds on the synthetic application.
- The gate of phase 7 has to count the tests that ran. This server cannot promise that a test still runs, only that no patch took it away in a way it knows.

## Limitations

What the checks cannot see. The hidden oracles and the gate of phase 7 are the answer to these, not more rules here:

- The parser has no types. The server does not know what a method does, only what it is called. It cannot see application code that treats a test input in a special way, or a test that mocks the code it should test.
- The names of assertions are a fixed list. An assertion of a library that is not in it does not count (`then(x)` of BDD style is one), and neither does one inside a helper with variable arguments.
- Constants that come from another file are not followed, and neither is an expected value that another method changes after it gets it as an argument. Inputs of a test that change outside its assertions are not reported.
- A loop over a list that is empty when the test runs checks nothing, and the server does not see it.
- JUnit 4 tests stop running without an error if a patch removes the engine that runs them. Dependencies are not checked. The gate has to compare the number of tests that ran.
- Two Maven profiles that are active together are not checked together.
- Test annotations that the project composes itself (`@FastTest` with `@Test` in it) are not recognized as tests.
- A class of the application that already hides an exception can hide a different one, because there the server counts them per class.

What it refuses although it can be honest:

- Changing the message of an assertion, a test input that is written inside an assertion, or data files next to the tests.
- A new method in a test with the name and number of parameters of one that exists, a comparison with its own comparator, an expected value that is assigned again or changed after it was created, and a catch block that moves to another method of the test.
- A new catch block in the application that returns a default value, even when the new library needs it. A person has to make that change.
- New JUnit parameters in the `pom.xml`, and application classes with names such as `Test` or `Before`.
- Tests in Kotlin, Groovy or Scala, and files whose path is not plain ASCII. The server cannot change them.

Other limits:

- The summary of a test run can be forged by the code under test, which runs in the same JVM as the reports. It is information for the agent and never evidence for the gate. With a custom report directory it says that no tests ran.
- Text from the project reaches the agent through every tool, test messages included. Prompt injection is handled in phase 8.
- If the server is killed between two files of a patch, a part of the patch stays in the workspace.
- `audit/events.jsonl` is append-only because the server only appends. It is not tamper-evident until phase 7.
- Some migration notes cover traps that are also in the benchmark. `docs/EVALS.md` has to say so when results are published.
- The server uses the classic MCP server of the SDK. Phase 8 has to check it against the Claude Agent SDK, with builds that take minutes.
