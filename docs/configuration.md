# Configuration

Decision: [ADR 0013](decisions/0013-configuration.md). Loaders: `libs/config-java` (`com.chattoexplore.config.Config`),
`libs/config-py` (`cte_config.Config`).

## Rules

- `config/config.json` (committed) holds **all** non-secret settings, one section per service. It sits in its own
  directory so Compose can mount the directory read-only: a single-file bind mount keeps the old inode after
  `git pull` or an editor's atomic save, and the containers then lose the file. Relative paths in it are resolved
  against `config/`, hence the `../` prefixes.
- **Secrets live only in secret-registry-service** ([ADR 0018](decisions/0018-secret-registry-service.md)); there is
  no `.env`. In Docker each service gets its secrets from `secret-env` at start. For a run outside Docker, export
  the variable by hand for that shell.
- Every service finds `config.json` through the environment variable **`CONFIG_FILE`** (absolute path).
- An environment variable overrides any `config.json` key. Name = the key path split on dots and camelCase words,
  joined with `_`, uppercased: `web.db.host` → `WEB_DB_HOST`, `web.chatService.port` → `WEB_CHAT_SERVICE_PORT`.
- Code never supplies a default. A missing or invalid value stops the service at startup with one red line, e.g.
  `Missing config: web.db.host (set it in config.json)` or
  `Secret LLM_API_KEY is not set in secret-registry-service (set it: scripts/registry.sh set LLM_API_KEY)`,
  and exit code 1 — no stack trace.

## Keys

| Key | Type | Used by | Meaning |
|---|---|---|---|
| `web.db.host` | string | web | MySQL host |
| `web.db.port` | int | web | MySQL port |
| `web.db.name` | string | web | database (schema) name |
| `web.db.user` | string | web | MySQL user for web: `app_rw` (ADR 0011) |
| `web.db.pool.maxSize` | int | web | HikariCP maximum pool size |
| `web.chatService.host` | string | web | chat-service host |
| `web.chatService.port` | int | web | chat-service CTE1 port (same value as `chat.port`) |
| `web.chatService.timeoutSeconds` | float | web | read timeout while waiting for the next chat frame (covers queue wait + one LLM step) |
| `web.chat.displayTurns` | int | web | turns shown when the chat panel opens (`history` event) |
| `web.allowedOrigins` | list | web | `Origin` values accepted on the `/ws/chat` handshake (Platform §4) |
| `crawler.userAgent` | string | crawler | User-Agent sent to Wikimedia APIs (their policy asks for contact info) |
| `crawler.cacheDir` | path | crawler | on-disk HTTP cache (relative to the directory of `config.json`) |
| `crawler.requestIntervalSeconds` | float | crawler | minimum gap between HTTP requests (0.2 = at most 5 req/s) |
| `crawler.timeoutSeconds` | float | crawler | HTTP timeout |
| `crawler.maxRetries` | int | crawler | retries on 429/5xx and `maxlag`/`ratelimited` API errors (honours `Retry-After`) |
| `crawler.rulersCsv`, `crawler.figuresCsv` | path | crawler | source CSVs |
| `crawler.overridesFile` | path | crawler | manual corrections keyed by `source_key` (DP-10) |
| `crawler.outDir` | path | crawler | where `figures.json` and `crawl-report.md` are written |
| `protocol.maxPayloadBytes` | int | all CTE1 services | maximum CTE1 frame payload size in bytes |
| `search.host` | string | search-service | bind address (compose: `0.0.0.0`) |
| `search.port` | int | search-service, chat-service | CTE1 port of search-service |
| `search.model` | string | search-service | Gemini model used with Google Search grounding (must be offered to the key: `gemini-2.5-flash` is closed to new users) |
| `search.timeoutSeconds` | float | search-service | timeout of one Gemini call |
| `search.maxQueryChars` | int | search-service | longest accepted `SEARCH_REQ.query` (longer → `bad_request`) |
| `chat.host` | string | chat-service | bind address (compose: `0.0.0.0`) |
| `chat.port` | int | chat-service, web | CTE1 port of chat-service |
| `chat.queueCapacity` | int | chat-service | chat requests that may wait for the single worker (full → `busy`) |
| `chat.maxSteps` | int | chat-service | tool calls allowed per question (more → `agent_failed`) |
| `chat.historyTurns` | int | chat-service, web | earlier question/answer pairs passed to the LLM |
| `chat.maxQuestionChars` | int | chat-service, web | longest accepted question (longer → `bad_request`) |
| `chat.searchTopK` | int | chat-service | figures returned by `search_figures` |
| `chat.searchCandidates` | int | chat-service | keyword and semantic candidates merged by RRF |
| `chat.rrfK` | int | chat-service | RRF constant k (ADR 0006) |
| `chat.ragMinScore` | float | chat-service | best cosine below this lets the agent use `web_search` |
| `chat.figureDetailMaxChars` | int | chat-service | characters of `detail_md` given to the LLM by `get_figure` |
| `chat.promptsDir` | path | chat-service | prompt files (relative to the directory of `config.json`; edit, then restart) |
| `chat.db.host`, `chat.db.port`, `chat.db.name` | string/int/string | chat-service | MySQL location |
| `chat.db.user` | string | chat-service | MySQL user: `chat_ro`, SELECT only (ADR 0007) |
| `chat.db.pool.maxSize` | int | chat-service | HikariCP pool size |
| `chat.embedding.host`, `chat.embedding.timeoutSeconds` | string/float | chat-service | embedding-service for query vectors (port: `embedding.port`, model: `embedding.model`) |
| `chat.search.host`, `chat.search.timeoutSeconds` | string/float | chat-service | search-service for `web_search` (port: `search.port`) |
| `llm.model` | string | chat-service | model name sent to the OpenAI-compatible server (URL and key: registry) |
| `llm.temperature` | float | chat-service | sampling temperature |
| `llm.maxTokens` | int | chat-service | `max_tokens` per LLM call |
| `llm.reasoningEffort` | string | chat-service | `reasoning_effort` sent with every call; `none` stops thinking models (qwen3.5 on Ollama) from spending `max_tokens` on hidden reasoning |
| `llm.timeoutSeconds` | float | chat-service | timeout of one LLM call (connect + response) |
| `secretRegistry.host` | string | secret-registry-service, secret-env | registry address (server: bind address, clients: where to connect; compose sets both) |
| `secretRegistry.port` | int | secret-registry-service, secret-env | registry TCP port |
| `secretRegistry.timeoutSeconds` | float | secret-env, healthcheck | connect/read timeout of a registry call |
| `secretRegistry.dataFile` | path | secret-registry-service | encrypted secrets file (volume `secret-registry-data`) |
| `secretRegistry.keyFile` | path | secret-registry-service | master key file (volume `secret-registry-key`) |
| `secretRegistry.keys` | object | secret-registry-service | every secret: `{kind, secret, generate, readers}` (see below) |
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
| `timeline.searchMaxResults` | int | web | most results `/api/figures/search` returns |
| `timeline.searchMaxQueryChars` | int | web (API + search box `maxlength`) | longest accepted search query (above → 400) |
| `cache.ttlSeconds` | int | web | TTL of cached API responses in Redis |
| `cache.versionTtlSeconds` | int | web | how long `dataset_version` is cached in-process |
| `web.auth.bcryptCost` | int | web | BCrypt cost factor for password hashes |
| `web.session.timeoutMinutes` | int | web | server session timeout |

## Secrets (secret-registry-service)

`docker compose up` needs no preparation: `secret-registry-init` creates the master key and generates every
`generate: true` password on first start (never again, never printed). Keys without `generate` have **no value**
until the owner sets one; a service that needs an unset key stops with
`Secret <KEY> is not set in secret-registry-service (set it: scripts/registry.sh set <KEY>)`.

```bash
scripts/registry.sh keys              # what exists; generated passwords cannot be set
scripts/registry.sh show              # status of every key; secret values appear only as "set"
scripts/registry.sh set LLM_BASE_URL  # prompts (hidden for secrets) or reads stdin; applies without restart
```

| Key | kind | Generated | Readers | Meaning |
|---|---|---|---|---|
| `MYSQL_ROOT_PASSWORD` | password | yes | mysql, migrate | MySQL root password |
| `DB_APP_RW_PASSWORD` | password | yes | migrate, seeder, web | password of MySQL user `app_rw` |
| `DB_CHAT_RO_PASSWORD` | password | yes | migrate, chat-service | password of MySQL user `chat_ro` |
| `REDIS_PASSWORD` | password | yes | redis, web | Redis password |
| `LLM_BASE_URL` | url | no | chat-service | owner's OpenAI-compatible server (`http(s)://host[:port][/path]`) |
| `LLM_API_KEY` | token | no | chat-service | API key of that server |
| `GEMINI_API_KEY` | token | no | search-service | Google Search grounding |

`readers` are Compose service names: a request from any other container is answered `forbidden`. Add a new
secret to `secretRegistry.keys` (with its readers) in the same PR that starts reading it, and wrap the
service's command with `secret-env KEY -- …`.

Backups: copy **both** volumes; the data volume alone cannot be decrypted, and losing the key volume loses
every secret (`init` refuses to overwrite a data file it cannot read).
