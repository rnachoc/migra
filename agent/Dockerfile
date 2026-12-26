# Base images are passed by the Makefile from versions.env (pinned by digest).
ARG PYTHON_IMAGE
ARG UV_IMAGE

FROM ${UV_IMAGE} AS uv

# Python plus uv. Also used on its own by `make agent-lock` to regenerate uv.lock.
FROM ${PYTHON_IMAGE} AS tooling
COPY --from=uv /uv /usr/local/bin/uv
ENV UV_LINK_MODE=copy \
    UV_COMPILE_BYTECODE=1 \
    UV_PROJECT_ENVIRONMENT=/opt/venv \
    UV_PYTHON_DOWNLOADS=never \
    PATH="/opt/venv/bin:${PATH}"
WORKDIR /app

FROM tooling AS test
# Dependencies first, for layer caching. --frozen fails if uv.lock is out of date.
COPY pyproject.toml uv.lock ./
RUN uv sync --frozen --no-install-project
COPY src ./src
COPY tests ./tests
RUN uv sync --frozen
RUN useradd --uid 10001 --create-home agent && chown -R 10001 /app
USER 10001
CMD ["sh", "-c", "ruff check src tests && ruff format --check src tests && pytest"]

# What runs next to a step: the agent and nothing else. No compiler, no code of the application and no Docker.
FROM tooling AS runtime
COPY pyproject.toml uv.lock ./
RUN uv sync --frozen --no-dev --no-install-project
COPY src ./src
RUN uv sync --frozen --no-dev --no-editable
RUN useradd --uid 10001 --create-home agent
USER 10001
ENTRYPOINT ["python", "-m", "migra_agent"]
