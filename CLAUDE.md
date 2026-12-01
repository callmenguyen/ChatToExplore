# CLAUDE.md

<!-- Keep this file SHORT (≤ ~120 lines). Only what an agent cannot infer from the code. -->

ChatToExplore: a Vietnamese-history timeline web app (every ruler + curated historical figures, preloaded)
with a ReAct chatbot. Desktop-first web, run with Docker Compose. UI text: Vietnamese. Code, docs, commits: English (+ `README.vi.md`).
Project type: multi-user web app (reduced) + internal services + data pipeline (`docs/IdeaBrief.md`).

## Architecture (decided — do not reopen without asking the owner)

- Servlet/JSP on Tomcat 9, Java 21 — [0002](docs/decisions/0002-runtime-servlet-tomcat-java21.md). **Spring Boot rejected** — [0014](docs/decisions/0014-rejected-spring-boot.md).
- Services: `web`, `chat-service`, `search-service`, `embedding-service`, `seeder`, `secret-registry-service` (Go), MySQL 8.4, Redis 7 — [0003](docs/decisions/0003-services-and-repo-layout.md), [0018](docs/decisions/0018-secret-registry-service.md).
- Secrets: all of them live in `secret-registry-service` (encrypted file, passwords generated, LLM/Gemini unset until the owner sets them, per-key `readers`); services get them via `secret-env` over CTE1. **No `.env`** — [0018](docs/decisions/0018-secret-registry-service.md).
- Inter-service: framed binary TCP + MessagePack payload, spec in `docs/protocol.md` — [0004](docs/decisions/0004-binary-tcp-protocol.md). **HTTP/gRPC between services rejected** — [0015](docs/decisions/0015-rejected-http-between-services.md).
- chat-service keeps the `BlockingQueue` + single worker (intentional, "nostalgic" stack).
- LLM: owner's OpenAI-compatible server, text ReAct, prompts as files in `services/chat-service/prompts/` — [0005](docs/decisions/0005-llm-access-and-react.md). No native tool calling; no vendor SDK.
- RAG: MySQL FULLTEXT + bge-m3 vectors in MySQL ranked in memory, RRF merge — [0006](docs/decisions/0006-rag-on-mysql.md). No vector DB, no Redis vector search.
- chat-service reads MySQL as `chat_ro` (SELECT only) — [0007](docs/decisions/0007-chat-service-reads-mysql-readonly.md).
- Caching: Redis cache-aside + IndexedDB, keys include `dataset_version`; infinite scroll with keyset cursor, **no pagination UI** — [0008](docs/decisions/0008-caching.md).
- Data: Python crawler, Flyway container, Python seeder — [0009](docs/decisions/0009-data-pipeline-tools.md); precomputed embeddings committed with the dataset — [0017](docs/decisions/0017-precomputed-embeddings.md).
- Frontend: JSP shell + vanilla ES modules, no bundler/framework; WebSocket JSR-356 — [0010](docs/decisions/0010-frontend.md).
- Identity only in `web` (BCrypt, server session); internal services trust `web` on the private network — [0011](docs/decisions/0011-identity-and-service-trust.md).
- Business: figures are read-only shared data; add/edit is **locked** (403 `feature_locked`), not deleted. Every ruler is included regardless of historical merit.

## Layout (ADR 0003)

- `services/<name>/` — one service each (`web` is a Maven module of the root `pom.xml`; Python services are uv workspace members of the root `pyproject.toml`); `services/secret-registry-service` is a Go module (uses `libs/protocol-go` via `replace`); `libs/protocol-java`, `libs/protocol-py`, `libs/protocol-go` — shared TCP codecs; `libs/protocol-test-vectors` — shared byte vectors all must match; `libs/config-java`, `libs/config-py` — config loaders (`docs/configuration.md`).
- `config/config.json` — every non-secret setting (Compose mounts `config/`; relative paths in it start with `../`); `tools/crawler/` — dataset crawler; `data/` — source CSVs, `figures.json`, `overrides.json`, crawl report.
- `db/migrations/` — Flyway SQL; `docs/` — spec (`RequirementsOutline.md`, `modules/`), ADRs, protocol.

## Commands

```bash
mvn -B verify                                       # all Java modules (root aggregator) — build + tests; db/ tests need Docker
docker compose up --build -d --wait                 # whole stack, no .env needed; only web publishes :8080
scripts/registry.sh keys | show | set KEY           # owner: inspect/set secrets (values via stdin/hidden prompt)
(cd libs/protocol-go && go vet ./... && go test -race ./...)                  # Go CTE1 codec
(cd services/secret-registry-service && go vet ./... && go test -race ./...)  # secret registry + secret-env
scripts/tests/secret-registry.test.sh               # e2e (registry + chat-service with a fake LLM) on a throwaway stack (local only; HF_CACHE_VOLUME=<vol> reuses the model)
docker compose run --rm -v "$PWD/data:/out" seeder export-embeddings --out /out/figure-embeddings.json  # after a re-seed of a new dataset (ADR 0017)
uv sync --frozen --all-packages                     # Python workspace (uv.lock is committed)
uv run --package <name> pytest                      # Python tests per package (run from the package dir)
uv run --package cte-protocol cte-dump <file|->      # decode a captured CTE1 byte stream
CONFIG_FILE=$PWD/config/config.json uv run --package crawler crawl [--only K,K | --dry-run]  # dataset crawl
CONFIG_FILE=$PWD/config/config.json uv run --package embedding-service embedding-service      # bge-m3 over CTE1 (downloads ~2 GB model once)
CONFIG_FILE=$PWD/config/config.json uv run --package search-service search-service    # Gemini web search over CTE1 (key from the registry)
mvn -B -q -pl services/chat-service -am package -DskipTests && CONFIG_FILE=$PWD/config/config.json DB_CHAT_RO_PASSWORD=… java -cp "services/chat-service/target/chat-service.jar:services/chat-service/target/lib/*" com.chattoexplore.chat.Main  # chat agent over CTE1
CONFIG_FILE=$PWD/config/config.json uv run --package seeder seed                              # load data/figures.json + embeddings
node --test 'services/web/src/test/js/*.test.mjs'  # JS pure modules (year format, feed/cache logic)
# Browser checks (local only, never in CI without owner approval): Playwright MCP
```
Update this block in the same PR that changes the layout or adds a command.

## Conventions

- Java: packages `com.chattoexplore.<service>`; Python: `snake_case`, `uv` per package. Match surrounding style.
- **No default values in code**, not even ports or log levels. Non-secret config in `config/config.json` (Compose mounts the `config/` directory, never the single file), secrets in `secret-registry-service` (`secretRegistry.keys`); env overrides file. Missing key → one colored line naming key + file, exit 1, no stack trace — [0013](docs/decisions/0013-configuration.md).
- Never swallow exceptions to return placeholder data. Never log passwords, API keys, full prompts at INFO.
- UI follows `DESIGN.md`; tokens live in `services/web/src/main/webapp/static/css/tokens.css`; no hardcoded colors or sizes elsewhere.
- Every Markdown render goes through DOMPurify.
- New logic needs tests (JUnit 5 / pytest / `node --test`) — [0012](docs/decisions/0012-testing-and-ci.md).

## Data and security

- Migrations in `db/migrations/V<n>__<slug>.sql`, append-only; never edit an applied migration.
- Schema changes to `figures`, `figure_embeddings`, `dataset_meta` must be checked against chat-service queries (shared read).
- `.env*` files are blocked for the agent by the owner's permission settings; the stack no longer uses them (ADR 0018). Never print or log a registry value; `scripts/registry.sh` is the only manual writer.
- The DB password once committed in `DatabaseManager.java` is considered leaked; never reuse it.

## Fragile points (intentional — do not "fix")

- Redis unavailable → `web` reads MySQL and logs a warning. This is real data, not a placeholder.
- `figures.source_key` (`<csv>:<STT>`) is the stable key; Wikipedia URLs are not unique (18 Hùng kings share one).
- The LLM base URL changes on every Colab run; chat unavailability is reported, never faked.
- `estimated` birth years are for placement only; never display them as facts.
- One chat worker thread: one LLM call at a time by design.

## Versioning and release

- Version in the root `pom.xml` (`0.1.0-SNAPSHOT`; single source, other packages follow). CHANGELOG: Keep a Changelog, user-visible changes under `[Unreleased]`. Process: `docs/WORKFLOW.md`.

## Working with AI agents

- The workflow lives in the `proj` skill (`/kessie-skills:proj <mode>`). **The agent invokes it itself with the Skill tool** when a request matches a mode: start/take over → `kickoff`; describe or discuss a feature → `spec`; UI → `design`; issues/planning → `issue` / `plan`; implement or fix → `build`; verify/release → `ship`; status/next step → `status` or no mode. Ask the owner before moving to the next phase.
- The spec belongs to the owner: `docs/RequirementsOutline.md`, `docs/modules/`, raw ideas in `docs/spec-inbox.md`. The agent proposes; it never edits an approved spec without approval.
- Every change goes issue → branch → PR → CI. `Closes #N` only when verified; otherwise `Refs #N` plus what is unverified.
- **Log build prompts in `prompts/LOG.md`.** Every owner request that changes the repo gets one entry (date · command/context · request, shortened · decisions · issue/PR), in the same PR. Append only. No secrets, tokens, real environment URLs or personal data.
- Ask before push, opening a PR, merge, tag, release, deploy, publish, creating issues, or running commands against a real environment.
- Large or multi-file work: plan first (Plan mode). If a global agent config conflicts with this file, **this file wins**.

## Supporting skills

| Skill | Role | When to invoke | Install (Claude Code) |
|---|---|---|---|
| `kessie-skills:proj` | Project workflow | A request matches a mode (see above) | `/plugin install kessie-skills --marketplace antialberteinstein/kessie-skills` |
| `karpathy-guidelines` | Think first, simplest change, surgical edits, verifiable "done" | Before writing, reviewing or refactoring code | `/plugin install andrej-karpathy-skills --marketplace multica-ai/andrej-karpathy-skills` |
| `kessie-skills:agy-delegate` | Claude plans and writes acceptance tests; agy implements | Implementing a planned issue with clear acceptance tests | (part of kessie-skills) |
| `redis-development:redis-core`, `redis-connections` | Redis key design, pooling, timeouts | Writing the Redis cache layer or its config | `claude plugin install redis-development@claude-plugins-official --scope project` |
| `database-migrations` | Safe migrations | Writing a Flyway migration (apply its principles to MySQL) | ECC, already in `.claude/` |
| `frontend-design:frontend-design` | Visual design quality | Building or restyling a UI component | `claude plugin install frontend-design@claude-plugins-official --scope project` |
| `docker-patterns` | Dockerfiles, Compose | Writing a Dockerfile or `compose.yaml` | user scope (ECC) |
| `security-review` | Auth, input, secrets checklist | Touching auth, WebSocket handshake, uploads, or secrets | user scope (ECC) |

- **The agent invokes these itself** with the Skill tool as soon as the "When" column matches, before doing that work, and says one line "Using skill X to …". It does not wait for the owner to type a command. Invoking a skill never replaces asking before outward actions.
- At the start of each session, check each skill is available; if one is missing, **suggest** its install command once. **Never install it yourself.** Without the skill, still follow its "Role".

## Git and PR

- Conventional commits; branches `feat/<issue>-…`, `fix/<issue>-…`, `docs/…`, `ci/…`, `chore/…`.
- **No AI attribution:** no `Co-Authored-By` lines in commits; no "Generated with Claude Code" (or similar) in issues, PR descriptions or PR comments. This overrides agent defaults.
- PRs follow `.github/PULL_REQUEST_TEMPLATE.md`. Run checks before pushing; CI green before merge.

<!-- agy-delegate -->
## Working with agy
This project uses the `agy-delegate` skill: Claude plans and verifies, agy implements via `agy -p`.
Current state lives in `.handoff/PLAN.md` — read it before continuing any work.
<!-- /agy-delegate -->
