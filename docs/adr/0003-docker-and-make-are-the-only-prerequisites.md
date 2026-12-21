# ADR 0003: Docker and make are the only prerequisites

- Status: accepted
- Date: 2026-12-21

## Context

Migra is a portfolio project. Someone who clones it should be able to run it in minutes, without installing a JDK, Maven, Python, Node or any scanner. The project also needs several JDK versions at the same time (8, 11, 17, 21, 25), which is painful to manage on a host.

The author works on Windows 11 with Docker Desktop (WSL2 backend).

## Decision

1. The only host prerequisites are Docker (with Compose v2) and GNU make.
2. Every build, test, scan and tool runs inside a container with a pinned image (see ADR 0001). The Makefile only calls `docker` and `docker compose`.
3. The public entry points are `make up`, `make down`, `make test`, `make demo`, `make eval` and `make hooks`. A target that is not implemented yet fails loudly with "not implemented until phase N". It never succeeds silently.
4. On Windows, run `make` from WSL2 (Ubuntu), not from Git Bash. Reasons: WSL2 ships GNU make through the normal package manager, Git Bash does not ship make, and Docker Desktop integrates with WSL2 distributions directly.
5. The repository may live on the Windows drive and be used from WSL2 under `/mnt/c/...`. `.gitattributes` forces LF line endings so scripts work inside Linux containers.
6. The git pre-commit hook runs gitleaks inside Docker. We do not use the `pre-commit` Python framework, because it would add Python as a host prerequisite.

## Consequences

- Toolchain versions are identical on every machine and in CI.
- The first `make test` downloads images and Maven dependencies, so it is slow. Later runs use the cached volumes.
- Contributors on macOS and Linux run the same commands with no extra step.

## Limitations

- Bind mounts from `/mnt/c` are slower than the WSL2 native filesystem. If builds become slow, cloning the repo inside the WSL2 filesystem (for example `~/src/migra`) is the documented workaround.
- The full compose stack needs several GB of RAM. The exact figure is measured in phase 0 and written in `PROGRESS.md`.
