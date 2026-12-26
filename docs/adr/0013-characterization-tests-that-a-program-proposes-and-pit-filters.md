# ADR 0013: A program proposes the characterization tests, and PIT decides which ones stay

- Status: accepted
- Date: 2026-12-26

## Context

The recorded traffic (ADR 0012) shows what a client sees. It does not reach every branch, and when something changes it does not say where. Tests of single classes do both. A legacy application has few of them, and nobody remembers what most of its code should do. A characterization test does not need to know: it says what the code does today, right or wrong.

The plan was that a model writes these tests, with a fake model in this phase. A fake model that replays tests that a person wrote would only show that the person can write tests. And whoever proposes the tests, somebody has to throw away the bad ones: tests that do not compile, that fail sometimes, or that pass and check nothing.

## Decision

### Who proposes

1. **Without a model, a program proposes the tests.** The observer (`observer/`) runs in the JVM of the legacy application, creates its classes, calls their public methods and writes a JUnit 4 class with what happened. This is a known technique: EvoSuite and Randoop do it with random search. The observer is much smaller and has no random part, so the same application gives the same tests.
2. It starts with typical arguments. Then it tries `null`, empty and strange texts, and `false`, and it searches for the length or the number where the outcome changes. It keeps both sides of that limit. If a method refuses the typical arguments, it tries dates and other common texts until the method accepts them.
3. The interfaces that a class needs, such as a DAO, get a stand-in that finds nothing or one object. The test also expects the calls to them with their arguments, because for most of the service layer that is the behavior.
4. An outcome never has the message of an exception of the JVM or of a library, a hash code or a memory address, because those change with the version of Java. The names and messages of the application count.
5. A typical call that ends in a `NullPointerException` is left out. The object lacks something that only the running application gives it, and a test for that would say nothing true.
6. A model will propose test classes in the same way in phase 13: as files. `characterize.sh` already takes a directory with more tests, and it does not trust them more than its own.

### Who decides

7. A class stays only if it passes these filters, in this order (`verifier/characterize.sh`):
   1. It compiles. The classes with an error leave, and the others are compiled again.
   2. All its tests pass in three runs. Each run has a new JVM and another order. A class that stops the JVM or does not end fails, and the run goes on after it.
   3. **It raises the mutation score.** PIT makes small changes to the application and says which test classes notice each one. The filter takes the class that adds most, then the next one, and stops when no class adds anything. A class that only notices what others already notice is left out.
8. PIT runs once more with only the kept classes. That run gives the published score, and the command fails if the score did not go up.
9. PIT is 1.17.4, the last one for Java 8, with its default mutators and every class of the application, for both numbers (ADR 0001, `docs/EVALS.md`).
10. A test of the application that takes more than two seconds is left out of PIT, before and after. In the generated applications this is the test that starts the server. PIT would start it once for each change that it reaches.
11. The unit is the class and not the method. To take a method out of a class, the filter would have to edit code that a model wrote.

### Where it runs and where it stays

12. The observer, the proposed tests and PIT run in the sandbox without network (ADR 0004), because all of them run code that nobody has read. The commands that decide read files only and run outside of it.
13. The kept tests go to `src/characterization/java`, a protected path (ADR 0010). They bring one class of their own, `Observed`, which only needs the JDK. They do not use Mockito, Spring or any other library that a migration changes.
14. New tools: `pitest-command-line` 1.17.4 (Apache-2.0) and JUnit 4.13.2 (EPL-1.0, already used by the applications). They run in the sandbox and are not part of any image or jar of Migra. The observer is Java 8 code, because it runs in the legacy JVM.

## How it is tested

`make test-characterization` runs the unit tests of the observer. They propose tests for a sample class, compile them and run them. Then it runs all the filters on one package of the synthetic application, together with seven wrong classes from `verifier/bad-proposals/`: two do not compile, one always fails, one passes only once, one stops the JVM with status 0, one never ends and one checks nothing. Each one has to be rejected for its reason.

`make characterization-report` measures the three dev variants and writes `evals/reports/mutation-score-dev.json`.

## Limitations

- **A high mutation score here does not mean the same in a real application.** The generated applications are regular: many small classes with the same shape, without hidden state. The observer was written while looking at them. Expect less from code with long methods, static state or many libraries.
- The mutation score says how many small changes the tests notice. It does not say that a migration makes changes of that kind. Whether the net finds the planted traps is another metric, measured in phase 12.
- **The tests are strict.** They expect the calls to a DAO one by one. An honest change that asks the database in another way makes them fail, and a person has to decide.
- Of an exception that a library made, the tests only ask for its class. The code after a migration may write another message, and a client could read it. A change of the message inside the application is seen.
- The tests pin errors too. That is their purpose, but a reader could take a wrong result for a wanted one. The comment of each class says it.
- The stand-ins are simple: nothing, or one object with typical values. Behavior that needs two different objects, or an answer that depends on the question, does not appear.
- Nothing here covers DAO classes, jobs that stop the JVM or the start of the application. The recorded traffic reaches the first ones through HTTP.
- Without Spring there are no transactions, proxies or security around a class. The tests see the class alone.
- Every filter runs in one place, in one time zone and on one machine. A test that depends on them can pass three times.

## Alternatives considered

- **EvoSuite.** It proposes better tests for difficult code. Its last release is from [2021](https://github.com/EvoSuite/evosuite/releases), it uses random search with a time budget, and its tests need its own runtime library in the application. A runtime that a migration to Java 25 could break is the wrong base for this net.
- **Recorded answers of a model as the fake model.** Good to test the filters, and `bad-proposals/` does it. As the way to build the net it would only work for the applications that somebody recorded.
- **Keep every stable test.** Simple, but it doubles the number of classes to maintain and most of them add nothing. A test that sees nothing new still fails when something changes, and a person has to read it.
- **Line coverage as the filter.** Much faster. A test without any check has coverage, and that is the kind of test that this filter exists for.
