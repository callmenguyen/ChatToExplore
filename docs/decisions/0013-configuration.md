# 0013. Configuration: config.json + .env, fail fast, no defaults in code

- Status: Accepted (owner's standing rule)
- Date: 2026-12-01 · Decision maker: project owner

## Decision
- `config.json` (committed) holds all non-secret config for all services, one section per service.
- `.env` (git-ignored) holds only secrets; `.env.example` lists every key. Environment variables override `config.json`.
- Code never supplies defaults. A missing required key stops the service at startup with one colored line
  naming the key and the file; no stack trace.
- The DB password committed in history (`DatabaseManager.java`) is treated as leaked and rotated.
