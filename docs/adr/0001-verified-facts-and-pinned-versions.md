# ADR 0001: Verified facts and pinned versions

- Status: accepted
- Date: 2026-12-21
- All facts below were read from the cited source on 2026-12-21. Nothing here comes from memory. Re-verify before changing a version.

The machine-readable pins live in [`versions.env`](../../versions.env). This ADR explains them. If the two disagree, `versions.env` is a bug and this ADR is the intent.

## 1. Migration target

| Fact | Value | Source |
|---|---|---|
| Latest Java LTS | Java 25 (GA 2025-09-16) | https://endoflife.date/oracle-jdk |
| Latest Spring Boot GA | 4.2.1 (OSS support until 2027-12-31) | https://endoflife.date/spring-boot |
| Spring Boot 4.0 OSS end | 2026-12-31 | https://endoflife.date/spring-boot |
| Spring Boot 3.5 OSS end | 2026-06-30 (already ended) | https://endoflife.date/spring-boot |
| Boot 4.2 requirements | Spring Framework 7.1+, Java 17 to 27 | https://docs.spring.io/spring-boot/system-requirements.html |
| Hibernate ORM managed by Boot 4.2.1 | 7.4.18.Final, read from the spring-boot-dependencies 4.2.1 POM (`hibernate.version`) resolved in phase 1. An earlier reading of 7.4.15.Final was wrong | https://docs.spring.io/spring-boot/system-requirements.html, https://hibernate.org/orm/releases/ |

**Decision: the final target is Java 25 + Spring Boot 4.2.x (Spring Framework 7.1, Hibernate 7.4).**

Reasons: Java 25 is the current LTS. Spring Boot 3.5 is already out of OSS support, and 4.0 leaves it in ten days, so neither is a credible final target. Open source recipes reach Spring Boot 4.0 and Hibernate 7.1 (section 2). The last hop, Boot 4.0 to 4.2 and Hibernate 7.1 to 7.4, has no open source recipe. The agent does that hop, and the evidence report says so. That makes the hop a clean measurement of what the agent adds (ADR 0007).

Migra itself (`core`, `rewrite-worker`, `verifier`, `shadow`) also runs on Java 25 + Spring Boot 4.2.1.

## 2. OpenRewrite

### Distribution change

| Fact | Value | Source |
|---|---|---|
| Where current recipe releases are published | Code Genome repository, authenticated (`https://artifacts.codegenomeproject.org/maven`). Compiled MSAL binaries are for Moderne customers. Non-commercial users may build the module locally. | https://docs.openrewrite.org/running-recipes/popular-recipe-guides/migrate-to-java-25 |
| Last versions on Maven Central (frozen, August 2026) | rewrite-maven-plugin 6.46.1, rewrite-recipe-bom 3.38.0, rewrite-migrate-java 3.42.1, rewrite-spring 6.37.1 | https://repo1.maven.org/maven2/org/openrewrite/ (each `maven-metadata.xml`) |
| Current versions (Code Genome) | rewrite 8.138.0, rewrite-recipe-bom 3.86.0, rewrite-maven-plugin 6.96.0, rewrite-migrate-java 3.92.0 | https://docs.moderne.io/user-documentation/recipes/lists/latest-versions-of-every-openrewrite-module |

**Decision: pin the last Maven Central versions** of the plugin (6.46.1) and of each recipe module. Anyone who clones the repo can download them with no account and no token. ADR 0006 covers the licence side.

The BOM is not used. BOM 3.38.0, the last one on Maven Central, names module versions that are not there (checked on 2026-12-26). The modules are pinned one by one in `versions.env`: rewrite-migrate-java 3.42.1, rewrite-spring 6.37.1, rewrite-hibernate 2.25.0, rewrite-testing-frameworks 3.44.0, rewrite-logging-frameworks 3.32.0, rewrite-apache 2.30.0, rewrite-joda 0.10.1 and rewrite-static-analysis 2.41.1. Each one is the last version on Maven Central, and they work together with the plugin.

### Recipes we plan to use

| Step | Recipe | Module |
|---|---|---|
| Java 8 to 11 | `org.openrewrite.java.migrate.Java8toJava11` | rewrite-migrate-java |
| Java to 17 / 21 / 25 | `org.openrewrite.java.migrate.UpgradeToJava17`, `UpgradeToJava21`, `UpgradeToJava25` | rewrite-migrate-java |
| javax to jakarta | `org.openrewrite.java.migrate.jakarta.JakartaEE10`, `JakartaEE11` | rewrite-migrate-java |
| Spring Boot bridge | `org.openrewrite.java.spring.boot2.UpgradeSpringBoot_2_7` | rewrite-spring |
| Spring Boot 3 and 4 | `org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_5`, `org.openrewrite.java.spring.boot4.UpgradeSpringBoot_4_0` | rewrite-spring |
| Spring Framework | `org.openrewrite.java.spring.framework.UpgradeSpringFramework_5_3`, `_6_2`, `_7_0` | rewrite-spring |
| Hibernate | `org.openrewrite.hibernate.MigrateToHibernate60` to `MigrateToHibernate71` (each chains the previous one) | rewrite-hibernate |
| JUnit 4 to 5 | `org.openrewrite.java.testing.junit5.JUnit5BestPractices` (includes `JUnit4to5Migration`) | rewrite-testing-frameworks |
| log4j 1 to log4j 2 | `org.openrewrite.java.logging.log4j.Log4j1ToLog4j2` (`UpgradeLog4j2` only exists in newer releases) | rewrite-logging-frameworks |
| commons-lang 2 to 3 | `org.openrewrite.apache.commons.lang.UpgradeApacheCommonsLang_2_3` | rewrite-apache |
| Joda-Time to java.time | `org.openrewrite.java.joda.time.NoJodaTime` | rewrite-joda |

Sources: recipe YAML files under `src/main/resources/META-INF/rewrite/` in github.com/openrewrite/rewrite-migrate-java, rewrite-spring, rewrite-hibernate, rewrite-testing-frameworks, rewrite-logging-frameworks and rewrite-apache; https://docs.openrewrite.org/recipes/java/joda/time/nojodatime; https://github.com/openrewrite/rewrite-spring/blob/main/src/main/resources/META-INF/rewrite/spring-boot-40.yml.

**Checked on 2026-12-26 (phase 6):** `rewrite:discover` with the pinned modules lists every recipe of this table. The table had `UpgradeLog4j2`, which is not in these versions, and it was corrected. `UpgradeSpringBoot_4_0` is the last recipe for Spring Boot and `MigrateToHibernate71` the last one for Hibernate. The steps after them have no recipe.

## 3. Claude Agent SDK and MCP

| Fact | Value | Source |
|---|---|---|
| Python package | `claude-agent-sdk` 0.2.200, Python >= 3.10, 3.13 supported | https://pypi.org/pypi/claude-agent-sdk/json |
| Custom tools | `@tool(name, description, input_schema)` handlers, grouped with `create_sdk_mcp_server(...)`, passed in `ClaudeAgentOptions(mcp_servers=...)` | https://code.claude.com/docs/en/agent-sdk/custom-tools |
| Disable all built-in tools | `tools=[]` removes every built-in tool. `allowed_tools` only pre-approves and does not restrict. `setting_sources=[]` and `strict_mcp_config=True` ignore local settings and other MCP configs. | https://code.claude.com/docs/en/agent-sdk/custom-tools, https://code.claude.com/docs/en/agent-sdk/python |
| Authentication for the SDK | API key (`ANTHROPIC_API_KEY`). Third-party products may not offer claude.ai login or its rate limits. Subscription limits assume ordinary individual use. | https://code.claude.com/docs/en/agent-sdk/overview, https://code.claude.com/docs/en/legal-and-compliance |
| Headless CLI with a subscription | `claude -p` works with the subscription login or `CLAUDE_CODE_OAUTH_TOKEN`. `--bare` requires an API key and may become the default for `-p` | https://code.claude.com/docs/en/authentication, https://code.claude.com/docs/en/headless |
| MCP specification | 2026-07-28, transports stdio and Streamable HTTP | https://modelcontextprotocol.io/specification/latest |
| MCP Java SDK | `io.modelcontextprotocol.sdk:mcp` 2.2.1 (2026-12-10), MIT. Used by the sandbox tool server (ADR 0010). It brings Reactor, Jackson 3, json-schema-validator, itu, SnakeYAML Engine, jspecify and slf4j: Apache-2.0, MIT or MIT-0, read from their POMs on 2026-12-25 | https://repo1.maven.org/maven2/io/modelcontextprotocol/sdk/mcp/ |
| MCP Python SDK | `mcp` 2.4.1 (2026-12-21; 2.4.0 when this was first checked), Python >= 3.11 | https://pypi.org/project/mcp/ |

**Decisions:**
- The agent uses the SDK with `tools=[]` and only the Migra sandbox tools. The agent checks the tool list in the `system/init` message at every start, and a test also checks the request to the API. Tried on 2026-12-26 with 0.2.200: the list has the seven tools and nothing else, once `ENABLE_TOOL_SEARCH=false` removes the placeholder of the tool search.
- 0.2.205 exists since the check in phase 0. We stay on 0.2.200, because the tests ran with it. Its wheel is MIT and brings the Claude Code program 2.1.353, which has its own terms. The image is built on the machine of the user and is not distributed.
- Default mode is keyless (fake model). Real model runs use an API key with a spend limit. The `claude -p` subscription mode is documented only as personal use by the person running it on their own machine, never as a feature Migra offers to others.
- `mcp` 2.x is a new major version. Phase 14 reads its changelog before writing the server.

## 4. Mutation testing and scanning

| Fact | Value | Source |
|---|---|---|
| Latest PIT | pitest-maven 1.31.1. Since 1.31.0 the minimum runtime is Java 17 | https://repo1.maven.org/maven2/org/pitest/pitest-maven/, https://github.com/hcoles/pitest/releases |
| Last PIT that runs on Java 8 | 1.17.4 (1.18.0 raised the minimum runtime to Java 11) | https://github.com/hcoles/pitest/releases/tag/1.18.0 |
| JUnit 5 plugin | pitest-junit5-plugin 1.2.3 needs pitest >= 1.19.4. 1.2.1 needs pitest >= 1.15.2 and compiles to Java 8 | https://github.com/pitest/pitest-junit5-plugin, https://raw.githubusercontent.com/pitest/pitest-junit5-plugin/1.2.1/pom.xml |
| OSV-Scanner | v2.8.1 (2026-12-22), Apache-2.0. Maven transitive resolution is on by default (deps.dev), `--offline` disables it, test dependencies are not supported when it resolves by itself. Offline it reads `osv-scalibr/Maven/all.zip` below the directory in `OSV_SCANNER_LOCAL_DB_CACHE_DIRECTORY` (tried on 2026-12-26) | https://github.com/google/osv-scanner/releases, https://google.github.io/osv-scanner/supported-languages-and-lockfiles/, https://google.github.io/osv-scanner/usage/offline-mode/ |
| OSV database for Maven | `https://osv-vulnerabilities.storage.googleapis.com/Maven/all.zip`, 10.9 MB and 7,427 advisories on 2026-12-26. It changes every day. Its advisories come from the GitHub Advisory Database, CC-BY 4.0 | https://google.github.io/osv.dev/data/, https://github.com/github/advisory-database |
| jdeps, jdeprscan | `jdeps --jdk-internals`, `jdeprscan --for-removal --release` (no release 6, 7 or 8) | https://docs.oracle.com/en/java/javase/17/docs/specs/man/jdeps.html, https://docs.oracle.com/en/java/javase/17/docs/specs/man/jdeprscan.html |
| Maven plugins for the analyzer | maven-dependency-plugin 3.8.1 (writes the tree as JSON) and maven-help-plugin 3.5.1. Both run on Java 8 (tried on JDK 8 on 2026-12-26) | https://maven.apache.org/plugins/maven-dependency-plugin/tree-mojo.html, https://maven.apache.org/plugins/maven-help-plugin/ |

**Decisions:**
- On JDK 8: pitest-maven 1.17.4 (plus pitest-junit5-plugin 1.2.1 when the code uses JUnit 5). On JDK 17 and later: pitest-maven 1.31.1 and pitest-junit5-plugin 1.2.3.
- The safety net mutation score (before and after characterization tests) is measured on the legacy app with PIT 1.17.4 only, so both numbers use the same PIT version.
- The gate rule "mutation score does not drop" compares steps that run on the same PIT version. When a step changes the PIT version, the gate compares against a re-baseline on the new version, and the report says so.
- OSV-Scanner runs offline with a downloaded database, in a container without network (decided in phase 3, ADR 0011).

## 5. Open source targets

| Target | Facts | Source |
|---|---|---|
| spring-petclinic/spring-framework-petclinic | Apache-2.0. `main` is Java 17 + Spring 7.1 + jakarta. Tag `v5.3.22` (2022-09-17) is Java 8, Spring 5.3.22, javax, JUnit 5.8.1, XML config | https://github.com/spring-petclinic/spring-framework-petclinic, https://raw.githubusercontent.com/spring-petclinic/spring-framework-petclinic/v5.3.22/pom.xml |
| mybatis/jpetstore-6 | Apache-2.0. Tag `jpetstore-6.0.2` (2016-11-28, commit `6fa36aad5fe55571a13b76a85802d31e6e355ed4`) is Java 6 bytecode, Spring 4.3.4, MyBatis 3.4.1, Stripes 1.6.0, log4j 1.2.17, JUnit 4.12 | https://github.com/mybatis/jpetstore-6, https://raw.githubusercontent.com/mybatis/jpetstore-6/jpetstore-6.0.2/pom.xml |

**Decisions:** use petclinic at tag `v5.3.22` (commit `f5ab6274bd81911b1aa6b8059f71d488c9e062d1`) and jpetstore at tag `jpetstore-6.0.2`. Both commits are pinned in `versions.env`.

Tried with the pinned JDK 8 image on 2026-12-26:

| Tag | `mvn package` on JDK 8 |
|---|---|
| petclinic `v5.3.22` | green, 62 tests |
| `jpetstore-6.1.0` | fails: its enforcer rule only allows JDK 11, 17, 18, 19 and 20. Without the rule, git-commit-id-plugin 5.0.0 cannot load on Java 8 |
| `jpetstore-6.0.2` | green, 4 tests |

The later tags `jpetstore-6.2.0` and `jpetstore-6.3.0` are Java 17. jpetstore 6.0.2 starts at Spring 4.3, so the Spring 4 to 5 step is also tested on code that Migra's author did not write. It has only 4 tests of its own, which makes it a good target for the characterization tests of phase 5.

## 6. Container images

Exact tags and digests are in `versions.env`. Notes from verification:

- Temporal: the `temporalio/docker-compose` repo is archived and `temporalio/auto-setup` stopped at 1.23.1. We use the Temporal CLI dev server (`temporalio/temporal`, `server start-dev`), one container with a file database on a volume and its own UI. Source: https://github.com/temporalio/docker-compose, https://github.com/temporalio/samples-server/tree/main/compose
- Temporal SDK for Java: `io.temporal:temporal-sdk` and `temporal-testing` 1.42.0, Apache-2.0 (https://repo1.maven.org/maven2/io/temporal/temporal-sdk/, checked 2026-12-26). Used by `core` (ADR 0015).
- `core` takes these versions from Spring Boot 4.2.1 and pins none of them itself: Flyway 12.11.0, PostgreSQL JDBC 42.7.15, Spring Kafka 4.2.1, Kafka clients 4.4.0 and Spring Security 7.2.1 (read from its dependency tree on 2026-12-26).
- Kafka: `apache/kafka:4.4.0`. The `latest` tag still points to 4.3.1, so we pin 4.4.0.
- Observability: `grafana/otel-lgtm` bundles an OpenTelemetry Collector, Grafana, Tempo, Prometheus and Loki in one container meant for development. We use it instead of a separate collector. Source: https://github.com/grafana/docker-otel-lgtm
- Maven images: `maven:3.9.16-eclipse-temurin-<N>-noble`. Maven 3.10.3 exists, but we stay on 3.9.x because it supports a Java 8 runtime. The 3.9.16 tags are not rebuilt since early October 2026, so their Temurin patch level is older than the plain `eclipse-temurin` images.
- PostgreSQL: 18.7. PostgreSQL 19.0 exists, but we pick the previous major until the tools we use document support for 19.
- Digests were read from the Docker Hub API (`/v2/repositories/<ns>/<repo>/tags`) and from the `docker-content-digest` header for ghcr.io.

## 7. Legacy versions for Brisa Pedidos (phase 1)

The synthetic legacy app (`targets/generator`, ADR 0008) and the legacy trap probes build with these exact versions. Each was read from Maven Central metadata on 2026-12-21.

| Library | Version | Note |
|---|---|---|
| Spring Framework | 4.3.30.RELEASE | |
| Spring Security | 4.2.20.RELEASE | the line that pairs with Spring 4.3 |
| Hibernate ORM | 5.2.18.Final | still `javax.persistence` |
| Jackson | 2.9.10.8 | |
| Jetty (embedded) | 9.4.58.v20250814 | Servlet 3.1, runs on Java 8 |
| Quartz | 2.3.2 | c3p0, mchange-commons and HikariCP-java7 excluded (not used) |
| log4j | 1.2.17 | end of life, deliberate in a legacy app |
| commons-lang | 2.6 | |
| Joda-Time | 2.15.2 | |
| PostgreSQL JDBC | 42.7.15 | runs on Java 8 |
| H2 | 1.4.200 | the app's own tests only |
| JUnit | 4.13.2 | |
| javax.servlet-api | 3.1.0 | |
| Maven plugins | compiler 3.14.0, surefire 3.5.4, jar 3.4.2, resources 3.3.1, install 3.1.4, clean 3.4.1, dependency 3.8.1 | run on Java 8 |

The modern probe side uses the Spring Boot 4.2.1 BOM (Spring Framework 7.1.1, Spring Security 7.2.1, Hibernate 7.4.18.Final), commons-lang3 3.21.0, H2 2.5.252, JUnit Jupiter 6.1.3 and jakarta.servlet-api 6.1.0.

## Limitations

- These facts are a snapshot of one day. Versions move. The date at the top is the only guarantee.
- Several documentation pages could not be read directly and were checked through the GitHub source or search summaries. Those facts are marked "not yet verified" above where it matters.
