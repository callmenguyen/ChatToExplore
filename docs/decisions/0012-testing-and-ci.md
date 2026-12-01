# 0012. Testing strategy and CI

- Status: Accepted (2026-12-01)
- Date: 2026-12-01 · Decision maker: project owner

## Decision
| Layer | Tooling |
|---|---|
| Java unit | JUnit 5, Mockito, AssertJ |
| Java integration | Testcontainers (MySQL 8.4, Redis 7) |
| Python | pytest (via `uv run`), recorded HTTP fixtures for the crawler |
| Protocol | shared hex test vectors checked by Java and Python codecs |
| JS | `node --test` for pure modules |
| Browser | Playwright, run locally by the agent/owner; **not in CI** without owner approval |
| LLM | a fake OpenAI-compatible server in tests only; real endpoint checked manually and reported |

- CI: GitHub Actions on every PR: Maven `verify`, `uv run pytest` per Python package, `node --test`,
  Docker image builds (no push in v1). Branch `main` protected; CI must pass.

## Consequences
- Revisit when: the owner approves e2e in CI (minutes/cost).
