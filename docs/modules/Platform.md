# Platform — Module breakdown

> Status: **Approved 2026-12-01**. Final authority: `docs/RequirementsOutline.md` §3.5 and §4.

## 1. Capabilities
- An operator starts the whole system on a clean machine with `docker compose up` (after filling
  `.env`), with the dataset seeded automatically.
- A visitor can register, log in and log out; passwords are stored hashed.
- Services communicate over one documented binary TCP protocol.
- Figure reads are served through a Redis cache that can never serve data from an old dataset version.
- Every service refuses to start when required configuration is missing, and says exactly what is missing.
- Every PR runs build and tests for all services in CI.

## 2. Services
| Service | Tech | Role | Exposed |
|---|---|---|---|
| `web` | Java 21, Servlet/JSP, Tomcat 9 | UI, accounts, figure read API, WebSocket relay to chat | `8080` (host) |
| `chat-service` | Java 21 | TCP server + request queue + ReAct agent; RAG over MySQL (read-only user) | internal |
| `search-service` | Python 3.12, `uv` | Gemini + Google Search over TCP | internal |
| `embedding-service` | Python 3.12, `uv`, sentence-transformers `BAAI/bge-m3` | Text → 1024-d vectors over TCP | internal |
| `seeder` | Python 3.12, `uv` (ADR 0009) | Migrations + dataset load, runs once | — |
| `mysql` | MySQL 8.4 | Data | internal |
| `redis` | Redis 7 | Cache | internal |

- The bge-m3 model is stored in a named volume (Hugging Face cache), not in the image.
- Health: every long-running service has a Compose healthcheck; dependents start only when healthy.

## 3. Flows
### 3.1. Startup
1. Each service loads `config.json` (mounted) and environment variables (`.env`); env overrides file.
2. Missing required key → print one colored line `Missing config: <key> (set it in <config.json|.env>)`,
   exit 1, no stack trace.
3. `seeder` runs after MySQL and embedding-service are healthy; `web` and `chat-service` wait for the
   seeder to complete successfully.
### 3.2. Figure read with cache (cache-aside)
1. Read `dataset_version` (cached in-process for `cache.versionTtlSeconds`).
2. Key `figures:v{version}:chunk:{cursor}:{limit}` / `figure:v{version}:{id}` / `figures:v{version}:unknown`.
3. Hit → return. Miss → query MySQL, store with TTL `cache.ttlSeconds`, return.
4. Redis unavailable → serve from MySQL and log a warning (intentional; documented in CLAUDE.md).

## 4. Fixed business rules
- **Accounts:** username 3–50 chars `[a-zA-Z0-9_]`, unique; full name 1–100 chars; password ≥ 6 chars;
  BCrypt hash; login failure message never reveals whether the username exists.
- **Sessions:** server session, cookie `HttpOnly`, `SameSite=Lax`; session timeout from config.
- **WebSocket:** handshake requires a valid session and an `Origin` matching `web.allowedOrigins`.
- **TCP protocol** (`docs/protocol.md`): every frame = fixed binary header (magic, protocol version,
  message type, request id, payload length) + payload; max frame size from config; unknown version or
  type → error frame, connection closed; every request has a timeout from config.
- **Config:** non-secret values only in `config.json`; secrets only in `.env`
  (`LLM_BASE_URL`, `LLM_API_KEY`, `GEMINI_API_KEY`, DB/Redis passwords). `.env.example` lists every key.
  No default values in code.
- **Secrets hygiene:** the hardcoded DB password currently in git history is rotated; no secret in any
  committed file.
- **Logs:** one line per event with service name, level, request id; never log passwords, API keys, or
  full prompts at INFO.

## 5. Data contract
- `users(id, username UNIQUE, password_hash, full_name, created_at, updated_at)` (column renamed from
  `password`; fresh DB, no migration of old rows).
- DB users: `app_rw` (web, seeder), `chat_ro` (chat-service, SELECT on figures/embeddings/dataset_meta only).
- Config keys are listed in `config.json` with a comment block in `docs/configuration.md`.

## 6. Upgrades and limits
- Single host, single instance per service in v1 (Compose). Redis makes it safe to add web replicas later.
- CI does not run browser end-to-end tests unless the owner approves (GitHub Actions minutes).

## 7. Acceptance criteria
| Code | Scenario | Expected |
|---|---|---|
| PF-01 | Clean machine, `.env` filled, `docker compose up` | All services healthy; `/` shows the seeded timeline; no manual step |
| PF-02 | Remove a required key from `config.json` | That service exits 1 with one colored line naming the key and file |
| PF-03 | Remove `LLM_API_KEY` from `.env` | chat-service exits 1 naming `LLM_API_KEY` and `.env` |
| PF-04 | Register with valid data, then log in | Logged in; DB stores a BCrypt hash, not the password |
| PF-05 | Register with existing username / short password / bad characters | Rejected with a specific message; nothing stored |
| PF-06 | Login with wrong password / unknown user | Same generic message for both |
| PF-07 | Logout, then open chat WebSocket | Rejected (4401) |
| PF-08 | WebSocket from a foreign Origin | Rejected |
| PF-09 | Second read of the same chunk | Served from Redis (hit visible in logs/metrics) |
| PF-10 | Dataset version bumped | Next read uses new keys; no old-version data served |
| PF-11 | Redis stopped | Reads still work from MySQL; warning logged |
| PF-12 | TCP frame with wrong magic / version / oversize length | Error frame, connection closed, service keeps running |
| PF-13 | `chat_ro` tries to write | Denied by MySQL |
| PF-14 | `git grep` for secrets in the repo | No passwords or API keys found |
| PF-15 | Open a PR | CI builds every service and runs unit + integration tests |

## 8. Handover
- Dockerfiles (multi-stage), `compose.yaml`, `config.json`, `.env.example`, `docs/protocol.md`,
  `docs/configuration.md`, CI workflow, protocol codec tests in Java and Python (shared test vectors),
  auth tests, cache tests (Testcontainers Redis).
- Report which checks ran on a real `docker compose up` and which only in tests.
