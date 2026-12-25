# Sandbox image for building and testing untrusted code (ADR 0004).
# One image per JDK. BASE_IMAGE is a pinned maven:3.9.x-eclipse-temurin-<N> image from versions.env.
# Runtime restrictions (read-only root, no network, limits) are applied by `docker run`, see sandbox/smoke-test.sh.
ARG BASE_IMAGE
FROM ${BASE_IMAGE}

RUN groupadd --gid 10001 sandbox \
 && useradd --uid 10001 --gid 10001 --home-dir /workspace --no-create-home --shell /usr/sbin/nologin sandbox \
 && install -d -o 10001 -g 10001 /opt/migra-probe
# /opt/migra-probe is owned by the sandbox user on purpose: if it can still not be written,
# the root filesystem is read-only (file permissions alone would allow the write).

# Maven only talks to the internal gate (sandbox/maven-gate). sandbox/run.sh sets the real MIGRA_MAVEN_URL, with
# the token of the run. The default has no token, so the gate refuses it.
COPY maven-settings.xml /etc/migra/maven-settings.xml
ENV MAVEN_ARGS="--batch-mode --no-transfer-progress --settings /etc/migra/maven-settings.xml" \
    MIGRA_MAVEN_URL=http://maven-gate:8080/no-token \
    HOME=/workspace

WORKDIR /workspace
USER 10001:10001

# The maven base image entrypoint writes into ~/.m2 and assumes a writable root. Not wanted here.
ENTRYPOINT []
CMD ["mvn", "--version"]
