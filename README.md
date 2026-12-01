<div align="center">
  <img alt="ChatToExplore: the timeline with the chat panel open" src="preview_images/preview.png" width="80%">
  <h3>A timeline of every Vietnamese ruler and of notable historical figures, with a chatbot that answers from the dataset.</h3>
  <p><a href="README.vi.md">Tiếng Việt</a></p>
  <img src="https://img.shields.io/badge/Java-21-blue" alt="Java 21">
  <img src="https://img.shields.io/badge/Python-3.12-yellow" alt="Python 3.12">
  <img src="https://img.shields.io/badge/Go-secret--registry-00ADD8" alt="Go">
  <img src="https://img.shields.io/badge/Tomcat-9-orange" alt="Tomcat 9">
  <img src="https://img.shields.io/badge/MySQL-8.4-lightgrey" alt="MySQL 8.4">
  <img src="https://img.shields.io/badge/Redis-7-red" alt="Redis 7">
</div>

**ChatToExplore** shows *when* people in Vietnamese history lived relative to each other and who ruled at the time.
The timeline holds **147 rulers and 496 historical figures**, crawled from Vietnamese Wikipedia, Wikidata and
Wikimedia Commons and preloaded at deploy. Anyone can browse it, search it by name (accents optional) and open a person's full record. A logged-in user
can ask the chatbot, which answers from our dataset first, falls back to Google Search only when it must, and
scrolls the page to the person it is talking about. The UI is in Vietnamese.

## Contents
- [Data policy](#data-policy)
- [Quick start](#quick-start)
- [Architecture](#architecture)
- [The CTE1 protocol](#the-cte1-protocol)
- [The chat agent](#the-chat-agent)
- [Trade-offs](#trade-offs)
- [Tests and CI](#tests-and-ci)
- [Development without Docker](#development-without-docker)
- [Repository layout](#repository-layout)
- [Data sources and licensing](#data-sources-and-licensing)

## Data policy

- **Every king and lord (*nguyên thủ*) is included, regardless of historical merit.** The rulers list
  (`data/sources/nguyen_thu.csv`) is complete by design: legendary Hùng kings, usurpers and short reigns sit next
  to celebrated emperors. Inclusion is a fact about the office, not a judgement.
- **Ruler cards and figure cards look different, and not only by color.** Both show a round portrait and the name;
  a ruler card is larger, gold-edged and ringed in lacquer red, sits at the year the reign began, and has a reign
  line running to the year it ended. A figure card sits at the person's birth year and, when born during a reign,
  is pinned to that reign's line. Spacing between cards is proportional to the years between them.
- **Estimated years are for placement only.** When only a death year or a century is known, the crawler estimates a
  birth year so the card can be placed. The app never shows that estimate as a fact; the detail pane labels it as an
  estimate. People with no usable date go to the "Chưa rõ thời điểm" list instead of the timeline.
- **Legends are marked.** Records whose dates are legendary carry a "Truyền thuyết" badge.
- **The data is shared and read-only.** Adding and editing figures is locked: the buttons show disabled ("Tính năng
  đang tạm khóa") and every write endpoint answers `403 feature_locked`. The chatbot refuses such requests with a
  fixed message and has no tool that writes data.

## Quick start

Requirements: Docker with Compose v2. No `.env` file is needed.

```bash
docker compose up --build -d --wait   # secrets → MySQL/Redis → migrations → embeddings → seed → services → web
open http://localhost:8080/
```

- **First run:** `secret-registry-init` generates the MySQL and Redis passwords and stores them encrypted in a volume.
  embedding-service downloads the bge-m3 model (~2 GB, kept in the `hf-cache` volume). The seeder reuses the
  precomputed vectors in `data/figure-embeddings.json`, so loading the dataset takes seconds. Later runs see an
  unchanged dataset and skip the seed.
- **Chat needs your LLM.** The chatbot talks to an OpenAI-compatible server that you run (for example on Colab), and web
  search uses a Gemini key. None of these has a default. Set them once; they apply without a restart:
  ```bash
  scripts/registry.sh set LLM_BASE_URL     # e.g. https://<your-server>/v1 (hidden prompt for secrets)
  scripts/registry.sh set LLM_API_KEY
  scripts/registry.sh set GEMINI_API_KEY
  scripts/registry.sh show                 # which keys are set; secret values are never printed
  ```
  Until they are set, the timeline works and the chat answers "Chatbot tạm thời không khả dụng". The chat-service log
  names the missing key.
- **Ports:** only `web` publishes a port (8080). Every other service is reachable only inside the Compose network.
- **Reset:** `docker compose down -v` deletes MySQL, the model cache **and all secrets**; the next `up` generates new
  passwords. Back up the `secret-registry-data` and `secret-registry-key` volumes if you need to keep them.

## Architecture

```mermaid
flowchart LR
    B[Browser<br/>JSP shell + ES modules] -->|"HTTP: pages, /api/figures"| W
    B -->|"WebSocket /ws/chat"| W
    subgraph compose[Docker Compose network]
        W[web<br/>Java 21 · Tomcat 9]
        C[chat-service<br/>Java 21 · ReAct agent]
        S[search-service<br/>Python · Gemini + Google Search]
        E[embedding-service<br/>Python · bge-m3]
        R[(Redis 7<br/>cache)]
        M[(MySQL 8.4)]
        K[secret-registry-service<br/>Go · encrypted secrets]
        SD[seeder<br/>Python, runs once]
        W -->|"CTE1 CHAT_SUBMIT"| C
        C -->|"CTE1 SEARCH_REQ"| S
        C -->|"CTE1 EMBED_REQ"| E
        SD -->|"CTE1 EMBED_REQ"| E
        W -->|app_rw| M
        C -->|"chat_ro (SELECT only)"| M
        SD -->|app_rw| M
        W --> R
        K -.->|"CTE1 REGISTRY_GET"| W & C & S & SD
    end
    C -->|"HTTPS /chat/completions"| L["Owner's LLM server"]
    S -->|HTTPS| G[Gemini API]
```

| Service | Stack | Role |
|---|---|---|
| `web` | Servlet/JSP, Tomcat 9, Java 21 | Pages, read API with keyset infinite scroll, accounts (BCrypt, server session), chat relay over WebSocket, chat history |
| `chat-service` | Java 21 | Text ReAct agent: one bounded queue, **one worker thread** (one LLM call at a time, on purpose) |
| `search-service` | Python, google-genai | Web search: Gemini grounded in Google Search; returns text and source URLs |
| `embedding-service` | Python, sentence-transformers | BAAI/bge-m3, normalized 1024-d vectors |
| `seeder` | Python | Loads `data/figures.json` idempotently (SHA-256 check), stores vectors, bumps `dataset_version` |
| `secret-registry-service` | Go | The only place secrets live; generates passwords; each key has a list of services allowed to read it |
| `migrate` | Flyway | Applies `db/migrations/` (append-only) and creates the least-privilege users `app_rw` and `chat_ro` |

How a page loads: `web` serves a JSP shell. The ES modules fetch `/api/figures?after=<year>:<id>&limit=<n>` in keyset
order (anchor year → rulers first → id), with no page numbers. Responses are cached in Redis (cache-aside, keys
include `dataset_version`) and in IndexedDB in the browser. If Redis is down, `web` reads MySQL and logs a warning.

How secrets reach a service: each image starts through a small Go binary, `secret-env`. It asks the registry for
the keys that service needs over CTE1, puts them in the environment and `exec`s the real process. A missing or
refused key stops the service with one red line naming the key and the command that sets it. Values that may change
at runtime (LLM URL and key, Gemini key) are fetched per call instead.

## The CTE1 protocol

Services talk over framed binary TCP rather than HTTP ([ADR 0004](docs/decisions/0004-binary-tcp-protocol.md);
full spec in [docs/protocol.md](docs/protocol.md)).

```
offset 0      4    5    6     7                23       27
       +------+----+----+-----+----------------+--------+-------------------+
       | CTE1 | v1 |type|flags| request id (16)| length | MessagePack map   |
       +------+----+----+-----+----------------+--------+-------------------+
```

- A 27-byte big-endian header, then a MessagePack map. The encoding is **canonical** (sorted keys, smallest integer
  forms), so the Java, Python and Go codecs produce byte-identical frames. All three are checked against the same
  hex test vectors in `libs/protocol-test-vectors`.
- Request/response for `PING`, `SEARCH_REQ`, `EMBED_REQ` and `REGISTRY_GET`. Chat is a stream: `CHAT_SUBMIT` →
  zero or more `CHAT_EVENT` (status, `scroll_to`) → exactly one `CHAT_DONE` or `ERROR`.
- Errors are typed codes (`busy`, `in_flight`, `unavailable`, `agent_failed`, `forbidden`, …), never empty results.
  A bad frame never crashes a server.
- `uv run --package cte-protocol cte-dump <file>` decodes a captured byte stream for debugging.

## The chat agent

1. The browser sends `{type: "ask", text}` over `/ws/chat`. The handshake requires a logged-in session (else the
   socket is closed with 4401) and an allowed `Origin`.
2. `web` sends `CHAT_SUBMIT` with the user's last turns. chat-service queues it: a full queue answers "Hệ thống đang
   bận, vui lòng thử lại", and a second question from the same user answers `in_flight`.
3. The worker runs a **text ReAct loop** against the owner's LLM: `Thought / Action / Action Input` or
   `Final Answer`. The model has no native tool calling. Prompts are plain files in `services/chat-service/prompts/`;
   edit them and restart the service.

| Tool | What it does |
|---|---|
| `search_figures` | Hybrid search: MySQL FULLTEXT (accent-insensitive, so "tran hung dao" works) plus bge-m3 vectors held in memory, merged with Reciprocal Rank Fusion |
| `get_figure` | One full record (estimated birth years left out) |
| `web_search` | Gemini + Google Search through search-service; the answer must cite the sources |
| `scroll_to` | Tells the page to scroll to a card |

Some rules are enforced **in code, not left to the prompt**:
- add/edit requests get the fixed refusal before the LLM is called;
- `web_search` is allowed only after `search_figures` found no good match (best cosine below `chat.ragMinScore`), or
  when the user says our data is wrong;
- `scroll_to` only accepts ids returned in the same request;
- malformed output gets one corrective retry, then `agent_failed`; so does going past `chat.maxSteps`.

Answers are rendered as sanitized Markdown (DOMPurify). Only successful turns are saved to `chat_messages`. Reopening
the page shows your own history, never anyone else's.

## Trade-offs

Each decision has an ADR in [docs/decisions/](docs/decisions/) with what was rejected and when to revisit it.

| Decision | Why | What it costs |
|---|---|---|
| Servlet/JSP on Tomcat, no Spring Boot ([0002](docs/decisions/0002-runtime-servlet-tomcat-java21.md), [0014](docs/decisions/0014-rejected-spring-boot.md)) | Keeps the original stack and shows the plumbing (listeners, filters, JSR-356) | More hand wiring; no auto-configuration |
| Binary TCP + MessagePack between services, not HTTP/gRPC ([0004](docs/decisions/0004-binary-tcp-protocol.md), [0015](docs/decisions/0015-rejected-http-between-services.md)) | A small, fully specified protocol with streaming and typed errors, shared by three languages | Own codecs and test vectors to maintain; no off-the-shelf tooling (hence `cte-dump`) |
| Vectors in MySQL, ranked in memory; no vector DB ([0006](docs/decisions/0006-rag-on-mysql.md)) | 643 records × 1024 floats fit in a few MB; one database to run and back up | Linear scan per query; revisit past a few thousand records |
| Text ReAct, no native tool calling, no vendor SDK ([0005](docs/decisions/0005-llm-access-and-react.md)) | Works with any OpenAI-compatible server, including a small local model | A strict parser, corrective retries, and rules enforced in code |
| One chat worker thread ([0001](docs/decisions/0001-original-architecture-retroactive.md)) | The LLM server handles one request well; the queue makes load visible (`busy`) | Questions wait in line |
| chat-service reads MySQL as `chat_ro` ([0007](docs/decisions/0007-chat-service-reads-mysql-readonly.md)) | The agent cannot change data even if prompted to | A second DB user to manage |
| Secrets in a Go registry instead of `.env` ([0018](docs/decisions/0018-secret-registry-service.md)) | `docker compose up` with no setup; generated passwords; least-privilege reads; LLM URL changes without restart | One more service; the master key sits on the same host as the data |
| Precomputed embeddings committed with the dataset ([0017](docs/decisions/0017-precomputed-embeddings.md)) | First deploy seeds in seconds instead of ~35 min of CPU embedding | ~3.5 MB in the repo per dataset version; must be regenerated when the data changes |
| No defaults in code ([0013](docs/decisions/0013-configuration.md)) | Every value is visible in `config.json`; a missing key fails fast with its name | A longer config file |

## Tests and CI

| Layer | Tooling | Run |
|---|---|---|
| Java unit + integration | JUnit 5, Testcontainers (real MySQL 8.4), embedded Tomcat 9 for the WebSocket handshake | `mvn -B verify` |
| Protocol | Shared hex vectors checked by the Java, Python and Go codecs | part of each language's tests |
| Python | pytest per package (crawler with recorded HTTP fixtures) | `uv run --package <name> pytest` |
| Go | `go vet`, `go test -race` | `cd services/secret-registry-service && go test -race ./...` |
| JavaScript | `node --test` for the pure modules (years, feed, detail, chat state) | `node --test 'services/web/src/test/js/*.test.mjs'` |
| End-to-end | Throwaway Compose stack with no `.env` and a test-only fake LLM: secrets, chat refusal, `unavailable`, a full ReAct loop over real MySQL + bge-m3, `scroll_to` | `scripts/tests/secret-registry.test.sh` (local only) |
| Browser | Playwright / headless Chromium | local only |
| LLM quality | The owner's real endpoint | manual |

GitHub Actions runs the Java, Python, Go, JS and Docker-build jobs on every PR. The end-to-end and browser checks are
not in CI because they are heavy (they build every image and download a 2 GB model).

## Development without Docker

```bash
uv sync --frozen --all-packages                       # Python workspace
mvn -B install -DskipTests                            # Java modules
export CONFIG_FILE="$PWD/config/config.json"
uv run --package embedding-service embedding-service  # needs nothing else
uv run --package search-service search-service        # reads GEMINI_API_KEY from secret-registry-service
DB_CHAT_RO_PASSWORD=… java -cp "services/chat-service/target/chat-service.jar:services/chat-service/target/lib/*" com.chattoexplore.chat.Main
DB_APP_RW_PASSWORD=… REDIS_PASSWORD=… mvn -pl services/web initialize cargo:run
```

Outside Docker there is no `secret-env`, so set the database and Redis passwords in your shell. Configuration rules
and every key are in [docs/configuration.md](docs/configuration.md). To rebuild the dataset, run
`uv run --package crawler crawl` (see [DataPipeline](docs/modules/DataPipeline.md)). After a new dataset, regenerate
the vectors with `docker compose run --rm -v "$PWD/data:/out" seeder export-embeddings --out /out/figure-embeddings.json`.

## Repository layout

```
services/web                      Servlet/JSP app (Maven module)
services/chat-service             ReAct agent (Maven module), prompts/ holds every prompt text
services/search-service           Gemini web search (uv package)
services/embedding-service        bge-m3 embeddings (uv package)
services/seeder                   dataset loader (uv package)
services/secret-registry-service  secrets (Go module), also builds secret-env
libs/protocol-{java,py,go}        CTE1 codecs; libs/protocol-test-vectors shared bytes
config/config.json                every non-secret setting (Compose mounts the directory)
libs/config-{java,py}             config.json + environment loaders
tools/crawler                     dataset crawler
data/                             source CSVs, figures.json, overrides.json, embeddings, crawl report
db/migrations                     Flyway SQL
docs/                             requirements, module specs, ADRs, protocol, configuration
```

## Data sources and licensing

- **Source lists:** `data/sources/nguyen_thu.csv` (rulers) and `data/sources/danh_nhan.csv` (figures), curated in this
  repository. Each row links to its Vietnamese Wikipedia article. Where the CSV and Wikidata disagree, the conflict
  is listed in `data/crawl-report.md`, and manual corrections go into `data/overrides.json`.
- **Text:** short info and detail text are derived from [Vietnamese Wikipedia](https://vi.wikipedia.org/) articles,
  available under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Every record keeps its Wikipedia
  URL, and the detail pane links to it. Reuse of `data/figures.json` must follow the same license.
- **Structured data:** dates, aliases and places come from [Wikidata](https://www.wikidata.org/)
  ([CC0](https://creativecommons.org/publicdomain/zero/1.0/)); each record keeps its Wikidata id.
- **Images:** loaded from [Wikimedia Commons](https://commons.wikimedia.org/). Each image is shown with its author,
  license and a link to its Commons file page ("Ảnh: <author>, <license>, Wikimedia Commons"), as each file's license
  requires.
- **Crawler etiquette:** the crawler rate-limits itself, honours `Retry-After`, caches responses on disk, and sends a
  User-Agent naming this project, as the Wikimedia API policy asks.
- **Fonts:** Noto Serif and Be Vietnam Pro (SIL Open Font License), self-hosted with their license files.
- **Code:** the repository has no license file yet.

## Documentation

[Requirements](docs/RequirementsOutline.md) · [module specs](docs/modules/) · [ADRs](docs/decisions/) ·
[protocol](docs/protocol.md) · [configuration](docs/configuration.md) · [design system](DESIGN.md) ·
[workflow](docs/WORKFLOW.md) · [changelog](CHANGELOG.md)

## Author

Nhat Nguyen - antialberteinstein.
