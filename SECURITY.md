# Security policy

## Reporting a vulnerability

Please do not open a public issue for security problems.
Use GitHub private vulnerability reporting on this repository ("Security" tab, "Report a vulnerability").
You will get an answer within 7 days.

## Scope

Migra runs untrusted legacy code and model-generated patches. The parts that matter most:

- The sandbox (`sandbox/`): no network except the internal Maven proxy, read-only root filesystem, non-root user, CPU, memory and time limits.
- The protected paths of the safety net (characterization tests, recorded traffic, normalization rules). The agent must never be able to change them.
- The hidden oracle tests. They must never be mounted into the sandbox.
- The audit log. It is append-only and hash-chained, and an independent verifier checks it.
- Prompt injection. Text inside legacy code (comments, strings, resource files) is data, never instructions.

A way to break any of these is a vulnerability. Please report it.

## Secrets

- No secret is ever committed. gitleaks runs in a pre-commit hook (`make hooks`) and in CI over the full history.
- `.env.example` holds placeholders only.
- Logs and telemetry carry identifiers, counts and timings, never source code or full prompts.

## Supported versions

Only the latest commit on `main` is supported while the project is before v1.0.0.
