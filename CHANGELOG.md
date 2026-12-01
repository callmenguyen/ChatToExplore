# Changelog

All notable changes to ChatToExplore are documented here. Format: [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), versioning: [Semantic Versioning](https://semver.org/).

<!-- Groups per version: ### Added · ### Changed · ### Fixed · ### Removed · ### Security · ### Maintenance · ### Upgrade notes -->

## [Unreleased]

### Added
- Project documentation: idea brief, requirements outline, module specs with acceptance criteria, ADRs 0001–0016, `DESIGN.md`.
- Source lists of rulers and historical figures (`data/sources/`).
- CI workflow, issue/PR templates, Dependabot.
- Inter-service protocol CTE1 (`docs/protocol.md`): framed binary TCP + MessagePack, with Java (`libs/protocol-java`) and Python (`libs/protocol-py`) codecs, servers and clients that produce byte-identical frames (shared test vectors), and a `cte-dump` debugging tool ([#12](https://github.com/callmenguyen/ChatToExplore/issues/12)).

- Configuration loader for Java (`libs/config-java`) and Python (`libs/config-py`): `config.json` + environment overrides, no defaults in code, a missing key stops the service with one red line naming the key and the file; `docs/configuration.md` lists every key ([#11](https://github.com/callmenguyen/ChatToExplore/issues/11)).

- Database schema as Flyway migrations (`db/migrations/`): `figures` (generated `anchor_year` + keyset index, accent-insensitive FULLTEXT), `figure_embeddings`, `dataset_meta`, `users`, `chat_messages`; least-privilege MySQL users `app_rw` and `chat_ro`; migration tests on a real MySQL 8.4 (Testcontainers) ([#15](https://github.com/callmenguyen/ChatToExplore/issues/15)).

- Dataset crawler `tools/crawler` (`uv run --package crawler crawl`): builds `data/figures.json` + `data/crawl-report.md` from the two source CSVs with Wikipedia, Wikidata and Commons; deterministic output, on-disk HTTP cache, rate limit and `Retry-After` retries, overrides file, validation that writes nothing on failure ([#13](https://github.com/callmenguyen/ChatToExplore/issues/13)).

- `embedding-service`: BAAI/bge-m3 sentence embeddings (normalized 1024-d float32) over CTE1 `EMBED_REQ`/`EMBED_RES`; checks the model dimension against config before listening; CPU-only PyTorch on Linux ([#16](https://github.com/callmenguyen/ChatToExplore/issues/16)).

- Seeder `services/seeder` (`seed`): loads `data/figures.json` into MySQL idempotently (SHA-256 check, upsert by `source_key`, deletes vanished rows, bumps `dataset_version`) and stores bge-m3 embeddings for new/changed figures; embeddings are fetched before the single write transaction, so a failing embedding-service changes nothing ([#17](https://github.com/callmenguyen/ChatToExplore/issues/17)).

- Public read API in `web`: `GET /api/dataset-version`, `/api/figures?after=<year>:<id>&limit=<n>` (keyset order anchor year → rulers first → id, no pagination), `/api/figures/unknown`, `/api/figures/{id}`; Redis cache-aside with dataset-versioned keys, MySQL fallback with a warning when Redis is down ([#18](https://github.com/callmenguyen/ChatToExplore/issues/18)).

- Dataset `data/figures.json`: 147 rulers + 496 historical figures crawled from vi.wikipedia, Wikidata and Commons, with `data/crawl-report.md` (0 unresolved; CSV/Wikidata disagreements listed) ([#14](https://github.com/callmenguyen/ChatToExplore/issues/14)).

- New home page: a public timeline of every ruler and figure in chronological order (rulers before figures in the same year), with ruler cards marked by a lacquer band and title, a "Truyền thuyết" badge, BCE years as "TCN", a "Chưa rõ thời điểm" list, infinite scroll without page numbers, an IndexedDB cache per dataset version and a "Thử lại" button when loading fails ([#19](https://github.com/callmenguyen/ChatToExplore/issues/19)).
- Fast first deploy: precomputed bge-m3 vectors in `data/figure-embeddings.json` are reused by the seeder for unchanged texts (`export-embeddings` regenerates them); the seeder prints embedding progress ([#22](https://github.com/callmenguyen/ChatToExplore/issues/22), ADR 0017).
- One-command start: `docker compose up --build` runs MySQL, Redis, Flyway migrations, embedding-service (bge-m3 cached in a volume), the seeder and `web`, in dependency order with healthchecks; only `web` publishes a port ([#22](https://github.com/callmenguyen/ChatToExplore/issues/22)).

- Detail pane: clicking a card or a "Chưa rõ thời điểm" entry opens the person's full record on the right (full screen on phones) — image with author/license/Commons credit, other names, years with precision, a labelled birth-year estimate, reign, dynasty, period, hometown, the sanitized detail text and Wikipedia/Wikidata links; closes with ×, Esc or Back and returns focus to the card; cached per dataset version; "Thử lại" on failure ([#20](https://github.com/callmenguyen/ChatToExplore/issues/20)).

- `search-service` on the new stack: `SEARCH_REQ {query}` → `SEARCH_RES {text, sources}` over CTE1 using Gemini with Google Search grounding; the Gemini key is read from secret-registry-service on every request (a key set later works without restart), and a missing key, registry refusal or Gemini failure comes back as `ERROR unavailable` with the reason instead of a made-up answer ([#25](https://github.com/callmenguyen/ChatToExplore/issues/25)).
- `secret-registry-service` (Go) holds every secret of the stack in one encrypted file: it generates the MySQL and Redis passwords on first start, keeps the LLM URL/key and Gemini key empty until the owner sets them with `scripts/registry.sh set KEY` (hidden input, no restart needed), and gives each secret only to the services listed as its readers. A service whose secret is missing stops with one line naming the key and the command that sets it ([#47](https://github.com/callmenguyen/ChatToExplore/issues/47), ADR 0018).

- `chat-service` (Java 21): the chatbot backend. A text ReAct agent on the owner's OpenAI-compatible LLM (prompts are files in `services/chat-service/prompts/`) answers from our data first: `search_figures` combines accent-insensitive MySQL FULLTEXT with bge-m3 vectors (RRF), `get_figure` reads a record (estimated birth years are never shown), `scroll_to` moves the timeline to a figure found in the same answer, and `web_search` (Gemini) is allowed only when our data has no good match or the question says our data is wrong, with its sources listed. Requests to add or edit figures get a fixed refusal. One request at a time per user; a full queue answers "Hệ thống đang bận, vui lòng thử lại"; an unreachable LLM answers "Chatbot tạm thời không khả dụng" and the log names the reason ([#26](https://github.com/callmenguyen/ChatToExplore/issues/26)).

- Chat panel on the timeline: "Hỏi về lịch sử" opens it; visitors see "Đăng nhập để trò chuyện" and no connection is made. Logged-in users chat over a WebSocket (`/ws/chat`, session required, foreign origins refused), see progress ("Đang tìm trong dữ liệu…"), get sanitized Markdown answers with their web sources, and the timeline scrolls to the person the answer is about. The conversation is kept: reopening the page shows your earlier turns, and only yours ([#27](https://github.com/callmenguyen/ChatToExplore/issues/27)).

### Changed
- Timeline: card names always show in full (no ellipsis); the reading chip appears only inside a reign and lists every reign in progress; a hovered or focused card highlights its reign in jade (thick line with a halo, a wash over the reign span, the end year labelled, other lines dimmed) ([#58](https://github.com/callmenguyen/ChatToExplore/issues/58)).
- Search by name from the top bar ("Tìm kiếm", shortcut `/`): accent-insensitive (gõ không dấu), also matches birth names and other names (e.g. "Lê Lợi" finds Lê Thái Tổ); choosing a result scrolls to the card and opens its detail. New endpoint `GET /api/figures/search?q=` and config `timeline.searchMaxResults`, `timeline.searchMaxQueryChars` ([#61](https://github.com/callmenguyen/ChatToExplore/issues/61)).
- Timeline: cards are independent and show only a round portrait and the name (ruler cards larger); spacing follows time (½ ruler card per 50 years); each ruler has a reign line (sub-timeline) from reign start to reign end in its own lane, and figures born during a reign are pinned to it; "Chưa rõ thời điểm" is a parent card whose people hang from it as a tree and which toggles them ([#56](https://github.com/callmenguyen/ChatToExplore/issues/56)).
- Timeline redesign: figures hang from a bronze rail under the ruler card before them; figure cards are minimal (round portrait + name) and open their years and short info on hover or focus; round portraits; no image area when a record has no image; the axis fills as you scroll, with a sticky year-and-reign chip and cards revealed on entry (off with reduced motion); cards stand apart with a gap of half their height; "Chưa rõ thời điểm" is a toggled stack of joined cards on the page background ([#54](https://github.com/callmenguyen/ChatToExplore/issues/54)).
- README rewritten in English with a Vietnamese `README.vi.md`: data policy (every ruler included regardless of merit, ruler vs figure cards, estimated years only for placement), one-command start and setting the LLM/Gemini keys, architecture diagram, CTE1 protocol summary, the chat agent's rules, trade-offs with their ADRs, test layers, and data sources and licensing (Wikipedia CC BY-SA 4.0, Wikidata CC0, Commons per-file attribution) ([#24](https://github.com/callmenguyen/ChatToExplore/issues/24)).
- CI also builds every service's Docker image on each PR (no push) and checks that `compose.yaml` is valid without `.env` ([#23](https://github.com/callmenguyen/ChatToExplore/issues/23)).
- `docker compose up --build` needs no `.env` any more: every service gets its secrets from `secret-registry-service` at start ([#47](https://github.com/callmenguyen/ChatToExplore/issues/47)).
- Adding and editing figures is locked: "Thêm danh nhân" and "Sửa" are shown disabled ("Tính năng đang tạm khóa"), and every figure write endpoint and the image upload answer 403 `feature_locked` ([#20](https://github.com/callmenguyen/ChatToExplore/issues/20)).
- Accounts: passwords are stored as BCrypt hashes (also on password change), registration rules per spec (username 3–50 `[a-zA-Z0-9_]`, full name 1–100, password 6 chars to 72 bytes), one message for any failed login, new session id on login, session cookie `HttpOnly; SameSite=Lax`, timeout from config ([#21](https://github.com/callmenguyen/ChatToExplore/issues/21)).
- Crawler: ruler short info drops Han-script parentheticals; impossible Wikidata years (outside the timeline range or death before birth) are ignored and reported instead of aborting the crawl; an override's `wiki_url` is fetched; Wikimedia User-Agent names the project repository ([#14](https://github.com/callmenguyen/ChatToExplore/issues/14)).
- `web` reads its database and chat-backend settings from `config.json` + `.env` (connects as `app_rw` through a HikariCP pool) and no longer creates the schema at startup ([#11](https://github.com/callmenguyen/ChatToExplore/issues/11)).
- Repository layout: `services/web` (Maven module under a root aggregator, Java 21), `services/search-service` (uv workspace member), `legacy/chat_executor` (outside the build). Run commands updated in README ([#10](https://github.com/callmenguyen/ChatToExplore/issues/10)).

### Removed
- The old polling chat (`/chat` servlet, `ChatBO`, `ChatDAO`, chat DTOs, `js/chat.js`, `css/chat.css`), replaced by the WebSocket chat ([#27](https://github.com/callmenguyen/ChatToExplore/issues/27)).
- The old local-LLM chat executor (`legacy/chat_executor`, Llama GGUF in-process), replaced by `chat-service` ([#26](https://github.com/callmenguyen/ChatToExplore/issues/26)).
- Server code for per-user figures and chat flags (`FigureServlet`, `ImageUploadServlet`, `FigureBO`, `FigureDAO`, `FlagDAO`, `UserFigure`); the old chat no longer saves figures ([#20](https://github.com/callmenguyen/ChatToExplore/issues/20)).
- Add/edit figure forms on the home page (editing is locked for shared figures) and the old chat widget, which returns with the new chat panel in #27 ([#19](https://github.com/callmenguyen/ChatToExplore/issues/19)).
- `database.sql`, the old `user_figures`/`flags` tables and the three default figures inserted at startup; `users.password`/`fullName` are now `password_hash`/`full_name` (fresh database, no data migration) ([#15](https://github.com/callmenguyen/ChatToExplore/issues/15)).

### Fixed
- `web` starts in a standalone Tomcat (Compose image): the connection pool names the MySQL driver class, which Tomcat does not auto-register from `WEB-INF/lib` ([#22](https://github.com/callmenguyen/ChatToExplore/issues/22)).
- The crawled dataset no longer overflows `figures.other_names` (long alias lists) and `figures.image_author` (long Commons attributions): both are `TEXT` now (migration V3) ([#22](https://github.com/callmenguyen/ChatToExplore/issues/22)).
- Vietnamese text sent from forms is stored correctly (requests are decoded as UTF-8) ([#21](https://github.com/callmenguyen/ChatToExplore/issues/21)).
- Chat works with the owner's Ollama server running qwen3.5: `llm.model` names the served model and the new `llm.reasoningEffort` (`none`) stops the thinking model from spending every token on hidden reasoning; chat-service logs the server's own error text (e.g. "model … not found") and treats an empty reply as unavailable instead of answering with nothing ([#60](https://github.com/callmenguyen/ChatToExplore/issues/60)).
- Timeline at 360 px: names next to the "Truyền thuyết" badge wrap between words instead of letter by letter, and the top bar fits on one row ([#61](https://github.com/callmenguyen/ChatToExplore/issues/61)).
- Chat scrolls to the person it answers about even when the model forgets to ask for it ([#63](https://github.com/callmenguyen/ChatToExplore/issues/63)).
- After an answer from Google about someone not in the dataset, the chat asks whether to add them; "có" gets the fixed refusal (adding is locked). When the web search fails, the chat says so instead of answering from the model's memory ([#63](https://github.com/callmenguyen/ChatToExplore/issues/63)).
- Web search uses `gemini-3.1-flash-lite` (`gemini-2.5-flash` is closed to new API users), and its failures log Google's own error text, e.g. the quota message ([#63](https://github.com/callmenguyen/ChatToExplore/issues/63)).
- The stack no longer loses its configuration after `git pull` or an editor's atomic save: `config.json` moved to `config/config.json` and Compose mounts the `config/` directory instead of the single file ([#65](https://github.com/callmenguyen/ChatToExplore/issues/65)).

### Security
- The database password hardcoded in `DatabaseManager.java` is removed from the code; it remains in git history and must be treated as leaked (rotate it) ([#11](https://github.com/callmenguyen/ChatToExplore/issues/11)).

[Unreleased]: https://github.com/callmenguyen/ChatToExplore/commits/main
