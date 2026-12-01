# Configuration

Decision: [ADR 0013](decisions/0013-configuration.md). Loaders: `libs/config-java` (`com.chattoexplore.config.Config`),
`libs/config-py` (`cte_config.Config`).

## Rules

- `config.json` (committed, repo root) holds **all** non-secret settings, one section per service.
- `.env` (git-ignored) holds **only** secrets; `.env.example` lists every key. Compose passes it with `env_file`; for a
  local run, export it: `set -a && . ./.env && set +a`.
- Every service finds `config.json` through the environment variable **`CONFIG_FILE`** (absolute path).
- An environment variable overrides any `config.json` key. Name = the key path split on dots and camelCase words,
  joined with `_`, uppercased: `web.db.host` → `WEB_DB_HOST`, `web.chatService.port` → `WEB_CHAT_SERVICE_PORT`.
- Code never supplies a default. A missing or invalid value stops the service at startup with one red line, e.g.
  `Missing config: web.db.host (set it in config.json)` or `Missing config: DB_APP_RW_PASSWORD (set it in .env)`,
  and exit code 1 — no stack trace.

## Keys

| Key | Type | Used by | Meaning |
|---|---|---|---|
| `web.db.host` | string | web | MySQL host |
| `web.db.port` | int | web | MySQL port |
| `web.db.name` | string | web | database (schema) name |
| `web.db.user` | string | web | MySQL user for web: `app_rw` (ADR 0011) |
| `web.db.pool.maxSize` | int | web | HikariCP maximum pool size |
| `web.chatService.host` | string | web | chat backend host (legacy executor until #26) |
| `web.chatService.port` | int | web | chat backend port |
| `crawler.userAgent` | string | crawler | User-Agent sent to Wikimedia APIs (their policy asks for contact info) |
| `crawler.cacheDir` | path | crawler | on-disk HTTP cache (relative to the directory of `config.json`) |
| `crawler.requestIntervalSeconds` | float | crawler | minimum gap between HTTP requests (0.2 = at most 5 req/s) |
| `crawler.timeoutSeconds` | float | crawler | HTTP timeout |
| `crawler.maxRetries` | int | crawler | retries on 429/5xx and `maxlag`/`ratelimited` API errors (honours `Retry-After`) |
| `crawler.rulersCsv`, `crawler.figuresCsv` | path | crawler | source CSVs |
| `crawler.overridesFile` | path | crawler | manual corrections keyed by `source_key` (DP-10) |
| `crawler.outDir` | path | crawler | where `figures.json` and `crawl-report.md` are written |
| `protocol.maxPayloadBytes` | int | all CTE1 services | maximum CTE1 frame payload size in bytes |
| `embedding.host` | string | embedding-service | TCP bind address |
| `embedding.port` | int | embedding-service | TCP listen port |
| `embedding.model` | string | embedding-service | Hugging Face / SentenceTransformer model name |
| `embedding.dim` | int | embedding-service | expected embedding vector dimension |
| `embedding.batchSize` | int | embedding-service | batch size passed to `model.encode` |
| `embedding.maxTexts` | int | embedding-service | maximum number of texts per `EMBED_REQ` |
| `embedding.device` | string | embedding-service | PyTorch device (e.g. `cpu`, `cuda`, `mps`) |
| `seeder.figuresFile` | path | seeder | dataset to load (relative to the directory of `config.json`) |
| `seeder.embeddingsFile` | path | seeder | precomputed vectors reused for unchanged texts (ADR 0017; relative to the directory of `config.json`) |
| `seeder.db.host`, `seeder.db.port`, `seeder.db.name` | string/int/string | seeder | MySQL location |
| `seeder.db.user` | string | seeder | MySQL user: `app_rw` |
| `seeder.embedding.host`, `seeder.embedding.port` | string/int | seeder | embedding-service address |
| `seeder.embedding.timeoutSeconds` | float | seeder | per-batch timeout (CPU bge-m3 is slow) |
| `seeder.embedding.batchSize` | int | seeder | texts per `EMBED_REQ` (≤ `embedding.maxTexts`) |
| `seeder.embedding.model`, `seeder.embedding.dim` | string/int | seeder | expected model and dimension; a mismatch stops the seed |
| `seeder.embedding.maxChars` | int | seeder | characters of each figure's text that are embedded |
| `web.redis.host`, `web.redis.port` | string/int | web | Redis for the figure cache |
| `web.redis.timeoutMillis` | int | web | Redis connect/read timeout (short: a dead Redis must not slow reads) |
| `web.redis.pool.maxSize` | int | web | Jedis pool size |
| `timeline.chunkSize` | int | web (UI) | cards per infinite-scroll request |
| `timeline.maxChunkSize` | int | web | largest `limit` accepted by `/api/figures` (above → 400) |
| `cache.ttlSeconds` | int | web | TTL of cached API responses in Redis |
| `cache.versionTtlSeconds` | int | web | how long `dataset_version` is cached in-process |
| `web.auth.bcryptCost` | int | web | BCrypt cost factor for password hashes |
| `web.session.timeoutMinutes` | int | web | server session timeout |

## Secrets (`.env`)

Create or complete it with `scripts/setup-env.sh` (random passwords for the required keys, prompts for the
optional ones, never overwrites, never prints values). `docker compose` reads `.env` from the repository root.

| Variable | Used by | Meaning |
|---|---|---|
| `DB_APP_RW_PASSWORD` | web, seeder, migrate | password of MySQL user `app_rw` |
| `DB_CHAT_RO_PASSWORD` | chat-service, migrate | password of MySQL user `chat_ro` |
| `MYSQL_ROOT_PASSWORD` | mysql, migrate | MySQL root password |
| `REDIS_PASSWORD` | web, redis | Redis password |
| `LLM_BASE_URL`, `LLM_API_KEY` | chat-service | owner's OpenAI-compatible server (URL changes per Colab run) |
| `GEMINI_API_KEY` | search-service | Google Search grounding |

Add each new key to this file in the same PR that starts reading it.
