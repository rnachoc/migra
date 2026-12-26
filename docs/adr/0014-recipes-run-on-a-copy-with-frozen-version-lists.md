# ADR 0014: The recipes run on a copy, and only see the versions of the allowlist

- Status: accepted
- Date: 2026-12-26

## Context

Each step of the plan (ADR 0011) names the OpenRewrite recipes that do the mechanical part. The runner has to apply them to code that nobody has read, say what each one changed, and give the same result next month.

Three facts make this harder than one Maven command:

- **Recipes look for versions while they run.** `UpgradeSpringFramework_5_3` means "the newest 5.3.x". The recipe reads that from `maven-metadata.xml` in the repository, so its result changes when somebody publishes a version. The Maven gate (ADR 0009) refused version lists for this reason.
- **A recipe does not fail when it cannot find an artifact.** It prints a warning and leaves that change out. In a test without network, `UpgradeSpringBoot_3_5` ended with success and left Spring on 5.3.
- **The recipes can leave code that does not build.** That is expected, because the model repairs what they leave. It must not be mistaken for a failure of the run.

## Decision

### The run

1. `rewrite-worker/recipes.sh <step-id> <plan-step> <jdk>` works on a step directory (ADR 0009). It copies the workspace and runs the Maven plugin of OpenRewrite on the copy, in the sandbox, with the gate as its only network. The recipes and the build of the application run code, so they get the same limits as every other build.
2. When the run ends well, a Java command outside the sandbox compares the copy with the workspace and takes only the files that changed. It leaves out the output of the build, and refuses links. When the run fails, the workspace does not change.
3. The recipes run on the JDK of the state before the step. On the newer one, types such as `javax.xml.bind` are missing, and recipes that look for them find nothing.
4. The application is compiled first with `failOnError=false`. Recipes need the types of the other modules, and code that is broken is what they are for.
5. `recipes.json` in the step directory says which recipes were asked for, which files changed and which recipes changed each one. The last part comes from the data tables of OpenRewrite. A changed file without a recipe was written by the build, and a reader can see it. The report has no source code.
6. The report also lists every artifact that a recipe asked for and did not get. A result with an entry there may be incomplete. Nobody has to find it in the output of Maven.

### Versions

7. **The gate answers `maven-metadata.xml` itself, from the allowlist.** The list has the versions that are allowed and no others. A recipe chooses the newest of them, so its result changes only when the allowlist changes, in a commit with a diff. The list of Maven Central never reaches the sandbox.
8. `make maven-allowlist` learns what the recipes need. It runs the whole plan on the generated application with every trap, against a throwaway proxy that allows version lists, and adds every artifact that was downloaded. Only code of the generator runs there, never code of an agent.
9. The recipe modules are pinned one by one in `versions.env`, and not through the BOM. The last BOM on Maven Central names versions that are not there (ADR 0001).
10. The modules stay external dependencies under their own licence (ADR 0006). They are downloaded when a step runs. The allowlist has their coordinates and the repository has no file of them.

### Measuring the recipes alone

11. `make recipes-report` measures ablation A of `docs/EVALS.md` on the dev variants. It follows the plan. Each step starts from the last green one, and a step that is not green is thrown away. The steps that depend on it are blocked.
12. A step is green when the build works, no test fails, at least as many tests run as in the legacy build, **and the analyzer does not ask for the step any more**. Without the last condition a recipe that does nothing would be green.
13. The hidden oracles run on every green step, on the JDK of that step. A green step in which one fails is a false green.

## How it is tested

Unit tests cover the comparison of the trees, the reading of the data tables and of the warnings, the commands and the version lists of the gate. `make test-recipes` runs two steps of the synthetic application through the gate: commons-lang 3 has to end green, and java.time has to end with code that does not compile. It also checks that a run that fails leaves the workspace as it was.

## Limitations

- **The allowlist comes from one application.** The recipes of another one can need other artifacts. Then the report names them, and a person adds them.
- The versions are those of the day when somebody made the allowlist. The recipes do not get newer patches until somebody makes it again.
- The modules on Maven Central are frozen (ADR 0001). There is no recipe for Spring Boot 4.1 or 4.2, or for Hibernate after 7.1.
- A recipe changes files that the step did not need to touch, such as the format of a POM. The report shows it, and nothing removes it.
- `RecipeResults` reads the warnings of OpenRewrite as text. Another version of the plugin can write them in another way, and then the list is empty without an error. The versions are pinned, and a unit test has the text of this one.
- Ablation A has no gate and no characterization tests. Its green is weaker than the green of Migra, and that is what it measures.

## Alternatives considered

- **Run the recipes from Java with the OpenRewrite libraries.** The worker would control each recipe. It would also have to do the work of the Maven plugin, and it would need the recipe modules on its class path, close to its own code (ADR 0006).
- **Copy a repository once and run without network.** It gave the same result for the steps that the copy covered. For the others the recipes left changes out without failing, and each question waited for DNS.
- **Let the gate pass the version lists of Maven Central.** Then the result changes with the day, and a build in the sandbox can choose a version that nobody has looked at.
