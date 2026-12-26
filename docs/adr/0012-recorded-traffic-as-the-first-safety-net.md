# ADR 0012: Recorded traffic is the first safety net, and it compares everything by default

- Status: accepted
- Date: 2026-12-26

## Context

A legacy application rarely has tests that say what it does. Its answers over HTTP do. If the old and the new version get the same requests with the same data, a difference in the answers is a change of behavior, and nobody had to write the expected result.

Two mistakes would make this net useless. If it compares too little, a change goes through. If it reports differences that mean nothing, a person stops reading it.

## Decision

### Where the requests come from

1. **An explorer makes the scenario by using the application.** It finds the operations in the Spring MVC annotations of the class files, reads the lists, and takes real ids, codes and names from the answers for the next requests. No model is involved. The same application with the same data gives the same scenario.
2. Every operation gets more than its normal use: a value that does not exist, a slash at the end of the path, an extension, another type in `Accept`, a `HEAD`, the other users and nobody. Every change gets empty content, broken content and content of another type. Clients do all of this, and the versions of the frameworks differ there.
3. Reads go first, so they see the initial data. Then come the changes: create, change, read and delete one item of each collection. The lists are read again at the end.
4. **A person adds requests only for the operations without a success** (`targets/replay/brisa/requests.yaml`). `coverage.json` names them. This rule exists for the benchmark: we know which traps are planted, and requests written for a trap would measure our memory and not the net.
5. The first user of the application's own file sends the normal requests. Passwords stay in memory. The recording has only the name of the user, and the value of a cookie is never written. A comparison uses the passwords of the legacy application, so a new version that changes one is different.

### What counts as the same

6. **Everything counts unless a rule says that it does not.** The status, the headers that a client uses (`Content-Type`, `Location`, `Cache-Control` and five more) and the whole body. Changes in other headers are listed once in the report and do not count.
7. JSON is compared as data: the order of the fields does not count, and `12.50` is `12.5`. The charset in the type of a JSON answer does not count, because JSON is always UTF-8 (RFC 8259, section 8.1). Text is compared exactly, and other content byte by byte.
8. **Rules are YAML that a person writes**, each with a name and a reason. A rule can ignore a value or the order of a list in one place of a JSON answer, replace a part of a text, or leave out a body that the server wrote and not the application. An ignored value still has to be there. A key with a typo is an error, because a rule that does nothing would not be noticed.
9. The report says how many answers each rule changed. A rule that hides much is visible.
10. There is no rule for ids. The database starts the same way each time, so an id is as repeatable as a name, and an id that changes is a finding (trap 6 of `docs/TRAPS.md`).

### What can be trusted

11. The scenario runs three more times against the legacy application, each with a new database. An answer that is not the same in all three is marked as unstable with its reason, and is not compared later. It is still sent, because later answers can depend on it. A replay that loses an answer, or more than one unstable request in ten, stops the recording: then the application stopped, and leaving those requests out would hide it.
12. A new version gets the same requests in the same order. A comparison with other requests, or without any stable one, is an error and never a success.
13. `verifier/replay.sh` ends with 0 for no difference, 1 for differences, and 2 or more when the comparison could not be done.

### Where it lives

14. The scenario, the rules and the recordings are outside every directory that the agent can see: the repository of Migra and `.data/replay`. For an application with its own repository they go to `.migra/`, which the tool server already protects (ADR 0010).
15. The application, its database and the verifier share a network without a way out, and it is removed after each run (`targets/lib/brisa-stack.sh`). The hidden oracles use the same start, and the verifier never gets their directory.
16. New libraries: `jackson-databind` and `jackson-dataformat-yaml`, both from the Spring Boot BOM that the project already uses. The HTTP client is the one of the JDK.

## How it is tested

`make test-verifier` records the synthetic application with every trap, checks that all the answers are the same in three replays, and then compares the recording with three more runs: the same build (no difference), the same build with the path rules of Spring Framework 6 (differences only in the requests with a slash or an extension), and the same build with the default charset of a new JDK (differences in the imported names).

The two changes are simulated with configuration, because there is no migrated application until phase 6. They show that the net sees the change. They do not show that it sees every change of a real migration.

## Limitations

- **It only sees HTTP.** Jobs, messages, files on disk and calls to other services are not compared, unless a later answer shows their effect.
- One request at a time. Problems of concurrency and speed do not appear here.
- **A value that depends on the date is the same in four runs of the same minute.** It looks stable and differs the next day. The generated applications have no such value. A real one needs a rule for it, and nothing warns about it yet.
- When a new version gives another id to a new item, the next requests for that item fail too. One cause gives several differences.
- The explorer reads annotations of Spring MVC on the class itself. Servlets, Struts, JAX-RS, mappings in XML or in a parent class are not found, so petclinic (HTML pages) and jpetstore (Stripes) have no recording. It sends JSON and does not fill HTML forms.
- An operation counts as covered with one success. It does not mean that every branch behind it ran. The characterization tests of phase 5 go further.
- The rule for the error pages of the server hides the text of those pages. If a client reads that text, this net does not see the change.
- The recordings hold answers of the application. For generated data that is fine. With real data they would hold personal data, and phase 11 has to solve it before any real traffic is recorded.

## Alternatives considered

- **A proxy that records real traffic.** It is better evidence and it is phase 11. A generated application has no real traffic.
- **OpenAPI and a fuzzer** such as Schemathesis. A legacy application has no OpenAPI file, and random values rarely get a success from an application that checks its input.
- **An existing diff tool** such as Diffy. It compares live copies and guesses the noise from two of them. Here the noise has to be zero or explained, and the rules have to be a file that a person signs.
- **A normalization of ids by default.** It would hide a change of the id strategy, which is a real defect for clients that keep ids.
