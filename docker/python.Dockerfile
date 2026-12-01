# syntax=docker/dockerfile:1
# Python services (uv workspace, ADR 0009). Build context = repository root.
#   docker build -f docker/python.Dockerfile --build-arg PACKAGE=seeder .
FROM ghcr.io/astral-sh/uv:0.13.9 AS uv

FROM python:3.12-slim AS build
COPY --from=uv /uv /usr/local/bin/uv
ENV UV_COMPILE_BYTECODE=1 UV_LINK_MODE=copy UV_PYTHON_DOWNLOADS=never
ARG PACKAGE
WORKDIR /app
# 1) third-party dependencies only (cached while the lock file is unchanged)
COPY pyproject.toml uv.lock ./
COPY libs/protocol-py/pyproject.toml libs/protocol-py/
COPY libs/config-py/pyproject.toml libs/config-py/
COPY services/search-service/pyproject.toml services/search-service/
COPY services/embedding-service/pyproject.toml services/embedding-service/
COPY services/seeder/pyproject.toml services/seeder/
COPY tools/crawler/pyproject.toml tools/crawler/
RUN --mount=type=cache,target=/root/.cache/uv \
    uv sync --frozen --no-dev --no-install-workspace --package "$PACKAGE"
# 2) workspace packages (non-editable, so the runtime image needs no sources)
COPY libs libs
COPY services services
COPY tools/crawler tools/crawler
RUN --mount=type=cache,target=/root/.cache/uv \
    uv sync --frozen --no-dev --no-editable --package "$PACKAGE"

FROM python:3.12-slim
RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --create-home app \
    && mkdir -p /home/app/.cache/huggingface && chown -R app:app /home/app
COPY --from=build --chown=app:app /app/.venv /app/.venv
# secrets come from secret-registry-service at start (ADR 0018); compose passes the secret-registry context
COPY --from=secret-registry /usr/local/bin/secret-env /usr/local/bin/secret-env
ENV PATH=/app/.venv/bin:$PATH PYTHONUNBUFFERED=1 HF_HOME=/home/app/.cache/huggingface
WORKDIR /app
USER app
