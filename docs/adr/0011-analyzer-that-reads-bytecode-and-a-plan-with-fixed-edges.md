# ADR 0011: An analyzer that reads bytecode, and a plan whose edges are fixed

- Status: accepted
- Date: 2026-12-26

## Context

Before Migra changes an application it needs an inventory, a risk for each module, and a plan: which steps, in which order. The plan decides how many pull requests a person has to review, and a wrong order gives red builds that no step can fix. The analysis runs code nobody trusts, because it builds the application.

The first idea was to run everything in the JDK 8 sandbox, with `jdeps` and `jdeprscan`. The JDK 8 has no `jdeprscan`, and its `jdeps` does not know what later releases removed.

## Decision

### Where it runs

1. `rewrite-worker/analyze.sh` builds a copy of the application in the JDK 8 sandbox, without network. In the same build, Maven writes the effective POM and the dependency tree of each module (`maven-help-plugin` 3.5.1 and `maven-dependency-plugin` 3.8.1, the versions that run on Java 8).
2. The analyzer, `jdeps` and `jdeprscan` run in the JDK 25 sandbox, also without network. They read the libraries from the original Maven repository, not from the copy that the build could write.
3. OSV-Scanner runs in its own image, without network, with the advisory database on disk.

### What it reads

4. **Bytecode, not source.** The class files have exact types, also for wildcard imports, lambdas and generated code, and they keep the line numbers. The Class-File API of Java 25 reads them, so there is no new library. Nothing of the application is loaded.
5. **The JDK's own data for what was removed.** `javac --release N` knows the public API of each release. The analyzer asks it for Java 8, 11, 17 and 25, and compares. There is no list to keep by hand, and it finds members too, such as `Thread.destroy()`. A class that a library of the module brings is not missing.
6. `jdeps --jdk-internals` adds the classes that were never public API, such as `sun.misc.BASE64Encoder`, and `jdeprscan --for-removal --release 25` the ones about to go.
7. **Calls whose behavior changes** come from short tables, each with its JEP: default charset (400), locale data (252), script engines (372), `setAccessible` on JDK classes (403).
8. **Packages that a step moves** (`javax` to `jakarta`, log4j 1, commons-lang 2, Joda-Time, JUnit 4, Jackson 2) are listed with their files. The names are also searched in strings and in configuration files and pages, where a rename of imports does not reach.
9. Configuration is read from `src/main`, `src/test` and the directories that the effective POM names, such as `WebContent`.
10. The reports have names, counts and line numbers. They never have source code. What could not be read or checked is in the list `skipped`, so that a gap does not look like a clean result. A tool that stops half way ends the analysis.

### Risk

11. One rule: a module is `high` when it has something that only a test notices, `medium` when the compiler notices everything, and `low` when nothing was found. The counts are next to it. There is no score, because no data supports one yet.

### Known vulnerabilities

12. OSV-Scanner in offline mode, with the database of `make osv-database`. The reasons: the scan has no network, the list of libraries of the application never leaves the machine, and the report names the database by its SHA-256, so two reports can be compared. Maven has resolved the tree already, so the scanner does not resolve it again. This answers the open question of ADR 0001, section 4.

### The plan

13. **The steps and the edges are fixed** (`Step` and `StepOrder`). Each edge has a reason and the official source where it was read. The application only decides which steps it needs. When a step in the middle is not needed, the order through it stays.
14. The step "javax to jakarta, Spring Boot 4 and Hibernate 7" of the first draft is two steps, `boot-3.5` and `boot-4.0`. The official guides ask for the latest 3.5 before 4.0, and a smaller step gives a smaller pull request.
15. Java 11 comes after Spring Boot 2.7 and not before, because Hibernate 5.2 was never tested on Java 11, and the 5.6 line of the bridge was.
16. Java 17 and Java 25 are steps of their own, so that a red gate points to one release. Java 25 waits for Spring Boot 4.0, which brings the first Hibernate line in this path that is tested with it.
17. A unit test checks all 8,192 subsets of steps: each has an order, and the order respects every dependency of the full graph.

## Limitations

- **The analyzer does not say how a library behaves after the upgrade.** It marks each file that uses Hibernate, Spring MVC or Spring Security, because their migration guides list changes that still compile. It does not say which of those changes applies. The traps of the benchmark include some of them (`docs/TRAPS.md`), and a rule for each one would tune the analyzer to our own benchmark.
- It counts places, not effort. A module with one finding can be harder than one with fifty.
- Locale and charset findings are about calls that can change, not about calls that will. A date pattern with only numbers is reported too.
- Reflection is matched inside one method. When the method names no JDK class, the finding only says that `setAccessible` is called. The application may be opening its own class, which keeps working.
- Names in text are found by their form. A name that the code puts together from parts is not found, and JavaScript files and SQL scripts are not read. In a JSP page, a name in an HTML comment counts, because the server runs the code there.
- A build that writes outside `target/` can leave class files of an older build in the copy. Only the `target` directory next to each POM is removed before the build.
- The build is code of the application. A hostile one can write false class files or a false dependency tree. The report is advice for a person and for the plan: the gate has its own evidence.
- The recipe names come from ADR 0001 and are not verified against the pinned versions until phase 6.
- The advisories are the ones of the day of the download. "No advisory" does not mean "safe".
- The order puts JUnit 5 as early as it can go. An application with no tests at all still gets no such step, and the report shows it as a module with zero test classes.

## Alternatives considered

- **OpenRewrite to read the source.** It resolves types too, but it needs the build to work inside its plugin, and phase 6 brings it anyway for the changes. The bytecode is there after any build.
- **A list of removed APIs from the migration guides.** It would be incomplete and nobody would update it.
- **OSV-Scanner through the Maven gate** (`--maven-registry`). It asks a public service for the advisories of each library, so the sandbox would need another way out, and two runs on different days would differ.
- **Edges computed from the findings.** The findings say what is there, not what a library supports. The order comes from documents, so it is written down with them.
