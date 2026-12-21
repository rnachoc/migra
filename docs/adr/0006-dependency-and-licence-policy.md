# ADR 0006: Dependency and licence policy

- Status: accepted (reviewed and accepted by the author on 2026-12-21)
- Date: 2026-12-21

## Context

Migra is a public repository under Apache-2.0. Its value depends on OpenRewrite recipes (ADR 0007). Verification on 2026-12-21 (ADR 0001) found:

- OpenRewrite core, `rewrite-maven-plugin` and `rewrite-recipe-bom` are Apache-2.0.
- The recipe modules we need (`rewrite-migrate-java`, `rewrite-spring`, `rewrite-hibernate`, `rewrite-testing-frameworks`, `rewrite-logging-frameworks`, `rewrite-apache`, `rewrite-joda`, `rewrite-static-analysis`) are under the Moderne Source Available License (MSAL).
- `io.moderne.recipe:*` modules are proprietary.
- Source: https://docs.moderne.io/user-documentation/recipes/lists/latest-versions-of-every-openrewrite-module

The MSAL text (https://docs.moderne.io/licensing/moderne-source-available-license) allows use, copying, internal distribution and derivative works under a non-sublicensable licence. It forbids offering the software to third parties as a service or inside a product whose value derives from the software, and removing licence notices.

## Decision

1. Migra's own code is Apache-2.0. It contains no code copied from MSAL or proprietary modules.
2. MSAL recipe modules are **external runtime dependencies**. The repository declares them by coordinates and pinned version (the last Maven Central releases, ADR 0001). It never vendors their jars or source, and never relicenses them.
3. The person who runs Migra downloads the recipes from Maven Central and runs them on their own code, on their own machine. That is the use MSAL allows.
4. Migra is not offered as a hosted service, and nothing in this repository sells or hosts recipe execution for third parties.
5. `io.moderne.recipe:*` proprietary modules are not used.
6. Every other dependency must have a licence compatible with distributing an Apache-2.0 project: Apache-2.0, MIT, BSD, EPL-2.0, MPL-2.0 or similar. Copyleft licences (GPL, AGPL) are allowed only for tools that run in their own container and are not linked (for example a scanner image).
7. The README states this split plainly: Migra is Apache-2.0, and the recipes it runs are under MSAL.
8. Each new dependency is pinned to an exact version and recorded in ADR 0001 or `versions.env`.

## Consequences

- Anyone can clone and run the project with no account or token.
- The recipes are frozen at the last Maven Central version until a decision changes that. Newer recipes from the authenticated repository are not used.
- If Migra ever becomes a commercial product or a hosted service, this ADR must be revisited first, because the MSAL restrictions would apply.

## Limitations

- This is an engineering reading of a licence, not legal advice.
- If the author does not accept the MSAL dependency, the alternative is Apache-2.0 modules only. That removes most recipes, and the agent would do all the mechanical work, which changes ablation A and principle 2.
