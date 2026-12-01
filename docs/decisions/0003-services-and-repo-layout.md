# 0003. Service split and repository layout

- Status: Accepted (2026-12-01)
- Date: 2026-12-01 · Decision maker: project owner

## Context
The project becomes a set of services (RequirementsOutline §3.5). Java services share protocol code; Python
services share a protocol codec too. One repo (monorepo) keeps changes atomic for a single maintainer.

## Decision
```
services/web               Java 21, Servlet/JSP (WAR)
services/chat-service      Java 21 (JAR)
services/search-service    Python 3.12, uv
services/embedding-service Python 3.12, uv, sentence-transformers BAAI/bge-m3
services/seeder            see ADR 0009
libs/protocol-java         shared TCP codec (Maven module)
libs/protocol-py           shared TCP codec (uv workspace member)
tools/crawler              Python, uv
data/                      sources/, figures.json, overrides.json, crawl-report.md
db/migrations/             Flyway SQL
compose.yaml, config.json, .env.example
```
- Root `pom.xml` = Maven multi-module (`libs/protocol-java`, `services/web`, `services/chat-service`).
- Root `pyproject.toml` = uv workspace (`libs/protocol-py`, Python services, crawler); each service has
  its own `pyproject.toml` and the workspace `uv.lock`; each Python service image installs with `uv sync --frozen --package <name>`.
- Each service has a multi-stage Dockerfile.

## Consequences
- Gain: one codec per language, atomic cross-service changes, one CI.
- Lose: services are not independently versioned (acceptable for one maintainer).
- Revisit when: services get separate owners or release cycles.
