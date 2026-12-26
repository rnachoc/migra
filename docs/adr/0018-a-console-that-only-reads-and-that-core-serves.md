# ADR 0018: A console that only reads, and that core serves

- Status: accepted
- Date: 2026-12-26

## Context

A run leaves a plan, decisions, numbers and pull requests. The API has them as JSON, and nobody reviews a migration in JSON. The person who has to decide needs to see which steps wait for them, what the gate saw, which answers changed and what the agent did.

## Decision

1. `console/` is an Angular application with four pages: the runs, one run with its plan as a graph, one step with the evidence of each attempt, and what waits for a person.
2. **The console only reads.** It has no button that changes a run. A person approves a pull request in the git host, where the rights are (ADR 0005, ADR 0017). Two places to approve would be two places to get it wrong.
3. Core serves the built files. There is one address, so there are no rules for other origins, and no web server more. The pages are in the hash of the address, so core only has to know one page.
4. The browser gets a strict content policy: only scripts, styles and requests of the same address, no inline code and no frames. The texts of the application and of the agent are written as text. Nothing in the console uses `innerHTML`.
5. The API key stays in the memory of the page. A reload asks for it again. Storage of the browser would outlive the person who sits there.
6. `core/evidence/evidence.py` collects what is behind the numbers of an attempt into one JSON file: both sides of each answer that changed, the tests that failed, the vulnerabilities, the files of the recipes and the events of the agent. The step runner writes it next to the facts, and core returns it. The gate never reads it, and an attempt without it is still decided.
7. The events of the agent have names, counts and times (ADR 0016). The console shows no prompt, because nobody keeps them.

8. The same components make a second page, `console/src/replay`, that goes through a recorded run moment by moment without core. Its answers come from the recording of the tests. It is for people who only want to look (`make replay`).

### New dependencies

9. Angular 22.3 and what its build needs (MIT), TypeScript 6.0 (Apache-2.0), Playwright 1.66 (Apache-2.0) and axe-core for the tests (MPL-2.0, not part of what is served). `package-lock.json` fixes every version, and no package may run a program when it is installed. There is no library of components and none for the graph: the plan is a dozen boxes in columns.

## How it is tested

- Unit tests of the layout of the plan, the words for each state, the key and the pages.
- Playwright does what a person does, on a desktop and on a phone. The answers of core are recorded from a real run (`make console-recording`), and the browser gets the content policy that core sends. An error in the browser fails the test.
- axe-core looks for problems with accessibility on every page (WCAG 2.2 AA). It finds only those that a program can find.
- `make test-run` checks that a real run leaves evidence that core can return.

## Limitations

- **The queue does not know what was merged.** Core does not ask the git host, so a pull request stays on the list. Deployments with many runs would need that.
- The queue looks at the ten newest runs, and the evidence is cut at 200 items per list and 2000 characters per text.
- The evidence has answers of the application. In a real application they may be personal data, and everybody with a key that can read would see them. The data of this repository are fictional.
- The evidence is a file in the jobs directory and not a row of the database, and the audit log does not cover it.
- The key is one per person and has no session, no expiry and no second factor (ADR 0015).

## Alternatives considered

- **Server-sent events for a run that is going on.** The console asks every five seconds. A step takes minutes, so nobody would see the difference.
- **Nginx for the files.** A container more, and rules for a second address.
- **Buttons to approve and merge.** They would need a token that can merge inside core.
