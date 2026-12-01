# Nhật ký prompt — ChatToExplore

Mọi yêu cầu của người dùng đã dựng nên dự án này, theo thứ tự thời gian. Mỗi yêu cầu dẫn tới thay đổi trong repo có một mục, được ghi trong cùng PR với thay đổi đó. Chỉ thêm mục mới, không sửa hay xoá mục cũ (yêu cầu sau thay đổi yêu cầu trước thì ghi mục mới và trỏ về mục cũ).

Quy tắc:
- **Yêu cầu:** rút gọn, giữ ý định sản phẩm và các ràng buộc người dùng nêu; bỏ phần trao đổi qua lại.
- **Quyết định:** những gì người dùng đã chốt khi agent hỏi lại (phương án được chọn, phần bị loại).
- Không ghi secret, token, mật khẩu, URL môi trường thật, email hay dữ liệu cá nhân.
- Prompt giao việc cho một giai đoạn lớn vẫn nằm ở `prompts/NN-slug.txt`; mục nhật ký chỉ trỏ tới file đó.

Mẫu một mục:

```markdown
## YYYY-MM-DD · <lệnh hoặc ngữ cảnh, ví dụ `/kessie-skills:proj build #12`>
- **Yêu cầu:** <ý định của người dùng, 1–3 câu>
- **Quyết định:** <đã chốt gì; "—" nếu không có>
- **Kết quả:** <issue/PR, file prompt giai đoạn nếu có>
```

---

## 2026-12-01 · discussion → `/kessie-skills:setup-project` → `/kessie-skills:proj kickoff` (takeover)
- **Request:** Refactor the project to be interview-ready. Owner targets Java backend roles (leaning fullstack, AI-agent optimization, DevOps). Turn it into microservices with Docker Compose, keep MySQL, keep Servlet/JSP and binary TCP between services ("nostalgic" stack), keep the request queue. Use the owner's own OpenAI-compatible LLM server (model, URL, key from config). Change the business: crawl a near-complete list of Vietnamese historical figures and **all** rulers (kings and lords, regardless of merit) from the two CSVs (script-first, sub-agents for gaps), preload at deploy; compact cards + right detail pane; unknown-date people in a left list; rulers in a distinct color placed by reign; add/edit locked for the future. Chatbot: ReAct + hybrid RAG (keyword + semantic) over our DB + Google Search, scrollIntoView tool over WebSocket, refuse add/edit. Redis cache and frontend cache with infinite scroll (no pagination). Use agy-delegate for implementation.
- **Decisions:** text ReAct (no native tool calling), prompts as files; local `BAAI/bge-m3` embedding service (sentence-transformers); uv per Python service, all in Docker; rulers anchored by reign start, card shows reign + birth/death; Hùng kings on the timeline marked legendary; keep Python Gemini search service; chat-service reads MySQL with a read-only user; timeline public, chat requires login; Redis cache-aside + IndexedDB keyed by dataset version; docs in English + `README.vi.md`; hotlink Wikimedia images with attribution; keep per-user chat history; sub-agents propose fixes for unresolved crawl rows, owner spot-checks; open registration; Java 21; MessagePack payload; Flyway container + Python seeder; design `claude` template customized (Noto Serif, Be Vietnam Pro, lacquer red). Plugins installed at project scope: frontend-design, jdtls-lsp, redis-development, Playwright MCP, ECC database-migrations/database-reviewer.
- **Result:** `docs/IdeaBrief.md`, `docs/RequirementsOutline.md`, `docs/modules/*`, ADRs 0001–0016, `DESIGN.md`, scaffold (CLAUDE.md, CI, templates), PR "docs: kickoff".

## 2026-12-01 · `/kessie-skills:proj plan` → `/kessie-skills:proj build #10`
- **Request:** Create milestones and issues for the approved plan; handle Dependabot PRs as proposed; no branch protection needed ("cứ làm đi"); start building with agy-delegate.
- **Decisions:** milestones 0.1.0 Timeline (#10–#24) and 0.2.0 Chatbot (#25–#27); merged Actions bumps (#3, #5), closed obsolete Maven bumps (#2, #4, #6–#9); branch protection not enabled (owner's choice); #10 done by Claude (cross-module git moves are not delegable), later scoped issues go to agy.
- **Result:** PR for #10 (repository restructure).


## 2026-12-01 · standing approval → `/kessie-skills:proj build #12`
- **Request:** "Work freely until done without asking for review; ask only for trade-offs and critical ADRs." Continue the backlog.
- **Decisions:** CTE1 spec written by Claude (27-byte header, canonical MessagePack with sorted keys so Java and Python are byte-identical, error codes incl. `truncated`/`timeout`/`unavailable`); shared hex vectors generated once and locked; implementation delegated to agy with Claude-written acceptance tests (Java + Python); CI runs pytest for every workspace member with tests.
- **Result:** PR for #12.

## 2026-12-01 · standing approval → `/kessie-skills:proj build #11`
- **Request:** continue the backlog autonomously (same standing approval as #12).
- **Decisions:** loaders read only `config.json` + process environment (Compose `env_file` / `set -a; . ./.env` locally), no `.env` parsing in code; config path comes from the required `CONFIG_FILE` variable; env name = key path in UPPER_SNAKE (`web.chatService.port` → `WEB_CHAT_SERVICE_PORT`); web validates every key in a `@WebListener` at startup and exits 1 on a missing one; runtime schema creation removed from `DatabaseManager` (Flyway owns the schema, #15); libraries delegated to agy against Claude's locked acceptance tests, web integration done by Claude.
- **Result:** PR for #11.

## 2026-12-01 · standing approval → `/kessie-skills:proj build #15`
- **Request:** continue the backlog autonomously.
- **Decisions:** schema written by Claude (data contract, not delegated); `anchor_year` as a STORED generated column with index `(anchor_year, kind, id)`; CHECK constraints for ruler reigns and date order; DB users created in `V2` from Flyway placeholders fed by `.env` (rotation = manual `ALTER USER`, applied migrations are never edited); MySQL must run with `--innodb-ft-min-token-size=1` because Vietnamese syllables are often 1–2 letters (Lê, Lý, Hồ); test-only Maven module `db` applies the migrations with Testcontainers (needs Docker); web DAOs renamed to the new `users` columns.
- **Result:** PR for #15.

## 2026-12-01 · standing approval → `/kessie-skills:proj build #13`
- **Request:** continue the backlog autonomously; crawler is script-first.
- **Decisions:** fixed data model (`model.py`) and locked acceptance tests (DP-01…DP-10, real CSV quirks: `c.240–137 TCN`, `thế kỷ III TCN`, two-span reigns, 18 Hùng kings on one URL) written by Claude, implementation by agy; Claude follow-ups: all crawler settings in `config.json` (`crawler.*`), retries with `Retry-After`, API error objects raise instead of looking like missing pages. Wikidata returns 429 without contact info in the User-Agent → asked the owner before the live crawl (#14).
- **Result:** PR for #13.

## 2026-12-01 · standing approval → `/kessie-skills:proj build #16`
- **Request:** continue the backlog autonomously.
- **Decisions:** handler/settings API and acceptance tests by Claude (fake encoder + one real tiny-model test from the HF Hub); torch from the PyTorch CPU index on Linux to keep images/CI small; service listens only after the model is loaded and its dimension matches `embedding.dim`; Dockerfile deferred to #22. Implementation by agy (its quota ran out right after; later tasks are implemented by Claude).
- **Result:** PR for #16.

## 2026-12-01 · standing approval → `/kessie-skills:proj build #17`
- **Request:** continue the backlog autonomously.
- **Decisions:** acceptance tests by Claude on real MySQL 8.4 (testcontainers-python) for DP-11…DP-14; agy's quota is exhausted (resets in ~7 days), so Claude implemented the seeder against the locked tests; fixed a bug in Claude's own test fixture (SQL split on `;` inside a migration comment) and re-locked it; embeddings fetched before the transaction; embedded text = identity fields + short info + start of detail, capped by `seeder.embedding.maxChars`.
- **Result:** PR for #17.

## 2026-12-01 · standing approval → `/kessie-skills:proj build #18`
- **Request:** continue the backlog autonomously.
- **Decisions:** `FiguresApi` (pure: path + query → status + JSON) behind a thin servlet so the whole contract is tested without a container; cursor stays `<year>:<id>` as specified, the `kind` tie-breaker is looked up from the id (unknown/stale cursor → 400); ENUM `kind` compared by index so rulers sort before figures; unknown list sorted by name; Jackson for JSON; Jedis pool with a short timeout; dataset version cached in-process for `cache.versionTtlSeconds`. Implemented by Claude (agy quota exhausted).
- **Result:** PR for #18.

## 2026-12-01 · standing approval → `/kessie-skills:proj build #14`
- **Request:** run the full crawl and commit the dataset.
- **Decisions:** owner approved the repository URL in the Wikimedia User-Agent (Wikidata returned 429 for a generic one); ruler short info = first sentence of the Wikipedia lead without "(chữ Hán: …)"; the live crawl aborted on Wikidata's Âu Cơ item (birth +2825, death +2520), so implausible Wikidata years are dropped and listed in the report; row 126 (no CSV link) resolved through an override whose `wiki_url` (Nguyễn Phúc Chú, Q1062945) is now fetched; 12-row spot check by Claude listed in the PR, owner spot check still open.
- **Result:** PR for #14.

## 2026-12-01 · "Đồng ý, cứ tự merge khi CI xanh, làm tiếp đi" → `/kessie-skills:proj build #21`
- **Request:** continue the backlog, merge on green CI.
- **Decisions:** `AccountService` (BCrypt via spring-security-crypto 7.2.0, cost from `web.auth.bcryptCost`) replaces LoginBO/RegisterBO/DAOs; duplicate detection by the UNIQUE key; dummy BCrypt check for unknown users (same message, similar timing); passwords over 72 bytes rejected (BCrypt truncates); password change on the profile page also moved to BCrypt (it compared and stored plain text); `Utf8Filter` on `/*`; session cookie HttpOnly + SameSite=Lax (Tomcat CookieProcessor), new session on login, timeout from `web.session.timeoutMinutes`; JWT dependencies removed; JSON via Jackson. Implemented by Claude (agy quota exhausted).
- **Result:** PR for #21.

## 2026-12-02 · "Đồng ý, cứ tự merge khi CI xanh, làm tiếp đi" → `/kessie-skills:proj build #19`
- **Request:** continue the backlog.
- **Decisions:** design follows the approved DESIGN.md exactly (tokens.css generated from it; Noto Serif + Be Vietnam Pro self-hosted, Latin + Vietnamese subsets); one column with year labels left of the axis, ruler band as the single accent; pure modules `years.js` (display rules) and `feed.js` (keyset chunks, versioned cache, `ensureLoaded` for chat scroll_to) tested with `node --test`; IndexedDB failure → cache disabled, never wrong data; century births derived from the crawler's fixed estimate formula (figure cards use the anchor year; ruler cards show "?" until the detail pane); card click/Enter dispatches `figure:open` for #20; index.jsp is public; old add/edit forms and the jQuery chat widget removed from the page; `node --test` added to CI (unit only, no browser). Real-browser check blocked: Playwright MCP needs Google Chrome, which is not installed; headless Brave runs were denied.
- **Result:** PR for #19 (Refs: browser checks TL-01/08/10/12/13/14 still open).
## 2026-12-02 · "Đồng ý, cứ tự merge khi CI xanh, làm tiếp đi" → `/kessie-skills:proj build #22`
- **Request:** continue the backlog; also asked what goes into `.env` (answered in chat with the key list from `docs/configuration.md`).
- **Decisions:** `compose.yaml` at the root; one `docker/python.Dockerfile` (build arg `PACKAGE`, uv two-step sync, non-editable venv, non-root) for embedding-service and seeder; `services/web/Dockerfile` (Maven build → Tomcat 9 JDK 21, `ROOT.war`, non-root); `config.json` and `data/` mounted read-only, Compose-network hostnames set through env overrides; secrets via `${VAR:?}` so a missing key stops `compose up` with its name; bge-m3 in the `hf-cache` volume; Redis without persistence (pure cache); only `web` publishes 8080. Secret scan done with regexes (gitleaks not installed; running it through Docker was denied).
- **Follow-ups in the same PR:** the first real `compose up` showed (1) the dataset overflows `other_names`/`image_author` → migration V3 + a seeder test that loads the whole committed dataset; (2) the seeder was silent for minutes → progress lines; (3) ~35 min of CPU embedding per fresh deploy. Owner asked why so slow / whether to use the LLM API / what goes in `.env`, then chose (AskUserQuestion) "Commit sẵn vector" → ADR 0017: `data/figure-embeddings.json` keyed by text hash, `PrecomputedEmbedder`, `export-embeddings`. Owner also asked for a script to write `.env` → `scripts/setup-env.sh` (agent cannot touch `.env*`; tested on a temp file).
- **Measured:** fresh MySQL volume + cached model → `up --wait` 18 s, seeder "Reusing 643 precomputed vectors" (was ~37 min). First standalone-Tomcat run showed "No suitable driver" (cargo had the driver on the system classpath) → pool names `com.mysql.cj.jdbc.Driver`, with a test.
- **Result:** PR for #22.

## 2026-12-02 · standing approval ("cứ tự merge khi CI xanh, làm tiếp đi") → `/kessie-skills:proj build #20`
- **Request:** continue the backlog with the detail pane.
- **Decisions:** pane as a third grid column on desktop (`--detail-width` ≈ 40vw), fixed full screen ≤ 768 px; card data shown at once, detail filled from `/api/figures/{id}` through the versioned IndexedDB cache (failures not cached, stale responses ignored); Markdown rendered by a small escaping renderer for the subset the dataset uses (h2/h3, paragraphs, lists, bold, italic), then DOMPurify 3.5.0 (vendored ES module, no bundler) with the same tag allowlist and no attributes; estimated birth years shown only as "Năm sinh ước tính: khoảng …"; Esc closes the pane before the sidebar; Back closes it (history entry while open); locked buttons are disabled with the tooltip on a wrapper (disabled buttons get no hover); legacy `/figure` and `/upload-image` → one servlet answering 403 `feature_locked` for every method; `POST/PUT/DELETE /api/*` likewise; dead per-user-figure code removed (tables were already dropped in V1). Real-browser check still blocked (Playwright MCP needs Google Chrome).
- **Result:** PR for #20.

## 2026-12-02 · owner messages on changing secrets after deploy → `/kessie-skills:proj build #47`
- **Request:** values like the LLM URL change after deployment; first "a side service that maps fixed names to changing values", then clarified: a registry service that other services *read* these values from over binary TCP instead of `.env` (not a proxy), in Go, stored in an encrypted file only the owner's script can write. Mid-build the owner widened it: "đưa toàn bộ .env vào registry-service (đổi tên thành secret-registry-service) và secret-registry-service đảm nhận luôn việc generate, không có giá trị mặc định ban đầu cho các biến, … các service khác log lỗi rõ ràng".
- **Decisions (plan approved in Plan mode):** `services/secret-registry-service` (Go) + `libs/protocol-go` (canonical MessagePack written by hand, pinned by the shared vectors); new frames `REGISTRY_GET 0x40` / `REGISTRY_VALUE 0x41`, new error `forbidden`; AES-256-GCM file + master key in a separate volume, both created by `secret-registry-init`; server mounts them read-only; `secret-registry-admin` (profile admin, no network) behind `scripts/registry.sh`; per-key `readers` checked against the peer IP; `secret-env` wraps every entrypoint (mysql/redis/flyway images rebuilt with it); generated passwords cannot be `set`; `scripts/setup-env.sh` removed; config libs now say "set it in secret-registry-service". ADR 0018.
- **Verified:** Go `vet` + `test -race` (protocol-go, service, CLI, secret-env), `mvn -B verify`, all pytest packages, `node --test`; `scripts/tests/secret-registry.test.sh` on a throwaway stack with no `.env`: 14/14 checks (stack healthy on generated passwords, values never shown, file encrypted, idempotent init, read-only mounts, `forbidden` for web → root password, clear "not set" line, owner `set` applies without registry restart, restart survives).
- **Result:** PR for #47.

## 2026-12-02 · "tiếp tục làm đến khi xong #27" → `/kessie-skills:proj build #23`
- **Request:** work through the backlog up to #27 (standing approval to merge on green CI).
- **Decisions:** Maven verify (Testcontainers), pytest per package, `node --test` and Go were already in CI; added a `docker` job (`docker compose config` + `docker compose build`, buildx, no push, no containers started — not an e2e run). Status-check job names listed in `docs/WORKFLOW.md` for when `main` gets protected.
- **Verified:** `docker compose build` locally (exit 0); CI run on the PR.
- **Result:** PR for #23.
## 2026-12-02 · "tiếp tục làm đến khi xong #27" → `/kessie-skills:proj build #25`
- **Request:** continue the backlog (search-service).
- **Decisions:** rewritten as uv package `search_service` (src layout like embedding-service): `SEARCH_REQ/RES`, sources from grounding chunks (unique http(s) only); internet-check hack, `python-dotenv` and the line protocol removed; `GEMINI_API_KEY` fetched with `REGISTRY_GET` per request and a new Gemini client per call; unset key / refusal / unreachable registry / SDK error → `ERROR unavailable` (SDK messages not forwarded, only the exception type and HTTP status, so the key never leaks); config `search.*`; compose service `search-service` (the configured reader).
- **Verified:** 12 pytest (fake registry server, fake Gemini client); throwaway compose stack: unset key → clear `unavailable` line, key set with `scripts/registry.sh` → used on the next request (fake key rejected by Gemini with 400). Unverified: a real Gemini + Google Search answer (needs the owner's key).
- **Result:** PR for #25 (Refs: real Gemini call).
## 2026-12-02 · "tiếp tục làm đến khi xong #27" → `/kessie-skills:proj build #26`
- **Request:** continue the backlog (chat-service).
- **Decisions:** Java 21 Maven module `services/chat-service` (CTE1 server on `chat.port` 7100). `ArrayBlockingQueue` + one platform worker thread (intentional); per-user in-flight set (`in_flight`), full queue → `busy`. Text ReAct with a strict parser (unknown tool = malformed; hallucinated `Observation:` cut; one corrective retry, then new error code `agent_failed`, also for `chat.maxSteps`). Write intent caught by regex file before any LLM call (fixed refusal). `web_search` gated in code: only after `search_figures` scored below `chat.ragMinScore`, or when the question disputes our data (phrase file). `scroll_to` only for ids seen in the same request. LLM via `java.net.http` `POST /chat/completions`, `stop: ["\nObservation:"]`; `LLM_BASE_URL`/`LLM_API_KEY` fetched from the registry per call (no restart after a Colab URL change). Hybrid search: FULLTEXT natural mode + dot product over all vectors in memory (reloaded when `dataset_meta.version` changes), RRF; embedding-service down → keyword-only results labelled for the model. All prompt texts in `services/chat-service/prompts/`, mounted read-only in compose. `legacy/chat_executor` and its CI step removed.
- **Verified:** 42 JUnit tests (parser, RRF, prompts incl. CH-17, agent with a scripted fake LLM incl. CH-06/07/08/11/12/13, LLM client against a local HTTP server, queue over real CTE1 incl. CH-09/10, hybrid search on Testcontainers MySQL as `chat_ro` incl. CH-04/05); e2e on a throwaway stack with a test-only fake LLM (refusal, `unavailable` with the missing key in the log, full ReAct loop over real MySQL + bge-m3). Unverified: answers from the owner's real LLM (CH-03/05/06 quality).
- **Result:** PR for #26 (Refs: real LLM).
## 2026-12-02 · "tiếp tục làm đến khi xong #27" → `/kessie-skills:proj build #27`
- **Request:** continue the backlog (chat over WebSocket + chat panel).
- **Decisions:** JSR-356 endpoint `/ws/chat` in `web`; the configurator refuses an `Origin` outside `web.allowedOrigins` (403, PF-08) and hands the session username to the endpoint (none → close 4401, CH-02). `ChatRelay` (no WebSocket types, testable alone) sends `CHAT_SUBMIT` with the user's last `chat.historyTurns` turns over CTE1 and maps frames to browser events; only `CHAT_DONE` is saved (question + answer in one transaction, web sources appended as "Nguồn:"). History is sent as a `history` event when the socket opens, so it is always scoped to the session user (CH-15). Browser `action` events carry `action: "scroll_to"` because `type` names the event. Chat panel: vanilla ES module + pure `chat-model.js`; visitors get the login prompt and no socket (CH-01); answers through `renderMarkdown` + DOMPurify; sources as http(s) links only. Old polling chat (`ChatServlet`, `ChatBO`, `ChatDAO`, DTOs, `js/chat.js`, `css/chat.css`) removed. Config `web.chatService.port` 7100, `web.chatService.timeoutSeconds`, `web.chat.displayTurns`, `web.allowedOrigins`. The test-only fake LLM in the e2e script now also calls `scroll_to` and echoes the question.
- **Verified:** JUnit relay/history on Testcontainers MySQL + a fake chat-service over CTE1, handshake tests on embedded Tomcat 9 (CH-02, PF-08, CH-14, CH-15); `node --test` 36; e2e 24/24 on a throwaway stack; local headless-Chromium check through CDP (Playwright MCP had no Chrome installed): CH-01, CH-03 scroll, CH-14, CH-16, input lock — two CSS bugs found and fixed (`.btn` beat `[hidden]`; visitor panel height). Unverified: answers from the owner's real LLM.
- **Result:** PR for #27 (Refs: real LLM).
## 2026-12-02 · "làm đi" (after #27) → `/kessie-skills:proj build #24`
- **Request:** do #24 (README) as proposed.
- **Decisions:** `README.md` in English (CLAUDE.md: docs in English) with the full technical story; `README.vi.md` covers the same policy, run steps and licensing, and points to the English one for architecture details. Mermaid diagram (GitHub renders it). Preview image replaced with a screenshot of the current UI (visitor view, no personal data). Code license not invented: the README says the repository has no license file yet (owner's decision). Badges no longer point at the old repository owner.
- **Verified:** every relative link and image path resolves; facts checked against the repo (dataset counts from `data/crawl-report.md`, fonts present, ADR numbers). Unverified: Mermaid rendering on GitHub (checked on the PR page).
- **Result:** PR for #24.

## 2026-12-02 · Owner request (timeline look) → `/kessie-skills:proj build #54`
- **Request:** clearer timeline with more motion; ruler cards slightly smaller; figure cards about half size and clearly inside a ruler's reign; round portraits as tall as the card; minimal figure cards that expand on hover (click opens the detail pane); no image or flag when there is no image. Follow-ups: cards must stand apart with a gap of half a card height; "Chưa rõ thời điểm" keeps a toggle, shows people as joined cards like a notification stack on the page background.
- **Decisions:** grouping follows server order (a figure belongs to the last ruler card before it), computed in a pure tested module `timeline-model.js`; hover panel is absolutely positioned so the list never jumps; no image → no image area (no flag: a flag would imply a nationality claim for every person); motion in `timeline-fx.js` (axis fill, sticky year/reign chip, reveal) and none under `prefers-reduced-motion`; desktop remembers the stack toggle in localStorage. Timeline.md §2 and TL-15 changed, TL-16–19 added, at the owner's request.
- **Verified:** `node --test` 40/40; local headless browser on the real stack: TL-15 (no placeholders), TL-16 (hover opens, next entry moves 0 px, click opens detail), TL-17 (95 of 160 loaded entries grouped; figure card 46 px vs ruler 144 px), TL-18 (axis fill and chip update; reduced motion leaves every entry visible), TL-19 (toggle hides, choice stored), TL-14 (360 px: 0 px overflow); no console errors.
- **Result:** PR for #54.

## 2026-12-02 · Owner follow-up (timeline spacing and reigns) → `/kessie-skills:proj build #56`
- **Request:** no rail joining figures to a ruler; cards independent, a figure card only smaller than a ruler card; gap = ½ ruler card × years / 50 so spacing follows time; ruler cards smaller with the same content as figure cards (portrait + name); "Chưa rõ thời điểm" people shown and spaced the same way, as children tree-linked to a "Chưa rõ thời điểm" parent card that toggles them. Then: each ruler card gets a sub-timeline from reign start to reign end, and figures born in that period are pinned to it.
- **Decisions:** gap computed in CSS from `--gap-years` set per entry (model `placeCard().gapYears`), with an 8 px minimum so same-year cards never touch (the formula alone gives 0). Reign lines live in lanes between the axis and the cards: greedy lane assignment in the pure model (the dataset needs 6 lanes in the Lê–Mạc–Trịnh–Nguyễn era); the end position is interpolated between card boxes (`yearToY`) and redrawn when the layout changes; past the last loaded card a line stops at that card until more load. A figure belongs to the latest reign that had begun and not ended at its birth year. Unknown children are spaced ½ ruler card apart (no years to scale by). Details moved into the hover/focus panel; Timeline.md §2, TL-04, TL-16–19 changed and TL-20 added at the owner's request; README policy lines updated.
- **Verified:** `node --test` 44/44; local headless browser on the real stack: 159/159 gaps match the formula, 65 reign lines drawn, Trần Thái Tông's line pins Trần Hưng Đạo, Hàn Thuyên, …; hover lights one line and its 3 cards, opens details with 0 px layout shift; click opens the pane; parent card toggles the 4 children and the choice is stored; 360 px: 0 px overflow; reduced motion: all entries visible; no console errors.
- **Result:** PR for #56.

## 2026-12-02 · Owner feedback (names, chip, highlight) → `/kessie-skills:proj build #58`
- **Request:** names on cards in full, never "…"; no "112 CN Thời Triệu Thuật Dương Vương" chip when the scroll position is not inside any reign; highlighted sub-timeline very large and clear, in another colour.
- **Decisions:** names wrap instead of truncating (cards grow); the chip now uses the year at the reading line (`yToYear`, inverse of `yearToY`) and the reigns in progress at that year (`reignsAt`), both pure and tested; it lists every overlapping reign (co-rulers with the same name once) and hides between reigns. Highlight colour jade (`--color-reign-active`), used nowhere else: 8 px line with a halo, a wash over the reign span, the end year label, the reign's cards outlined, other lines dimmed to 25%. The ruler-name chip state in the model (`rulerName`) was removed as unused.
- **Verified:** `node --test` 46/46; local headless browser: chip hidden at 18 entry positions outside reigns (e.g. 13 Thi Sách, 137 Sĩ Nhiếp), shown at 142 inside; active line 8 px jade with "Hết trị vì 1210", others at 0.25 opacity; long sidebar names wrap in full; earlier checks still pass (gaps, hover 0 px shift, click opens detail, toggle, 360 px no overflow, reduced motion, no console errors).
- **Result:** PR for #58.

## 2026-12-02 · Owner report ("thiếu nút tìm kiếm", chat always unavailable with Colab running) → `/kessie-skills:proj build #60 #61`
- **Request:** there is no search button; the chatbot keeps answering "Chatbot tạm thời không khả dụng" although the Colab LLM server is running.
- **Decisions:** chat cause found in the logs and by calling the server from inside chat-service (key never printed): the server serves `qwen3.5:9b-q4_K_M`, `config.json` still named `gemma-3-4b-it` → HTTP 404; qwen3.5 thinks by default and returned empty `content`. Fix in config (`llm.model`, new `llm.reasoningEffort: none`, a standard OpenAI parameter Ollama honours) plus clearer errors (server `error.message` in the log, empty content → unavailable). Search was out of scope in Timeline.md §6; added at the owner's request as a name-only search: server `LIKE` on `name`/`birth_name`/`other_names` with the existing accent-insensitive collation (FULLTEXT would drop 2-letter words such as "Lê", "Lý"), wildcards escaped, NFC-normalised, not cached; top-bar button + combobox, choosing reuses the chat's scroll-to flow and opens the detail pane. Fixed on the way: the top bar overflowed at 360 px once the button was added, and card names beside the legend badge wrapped letter by letter (from #58's `overflow-wrap: anywhere`). Timeline.md §3.4, §5, §6, TL-22 changed and TL-23–26 added at the owner's request.
- **Verified:** JUnit (chat-service `ClientsTest`/`ChatSettingsTest`, web `FiguresApiTest` incl. a servlet-level test that caught `q` being dropped) and `mvn -B verify` BUILD SUCCESS; `node --test` 50/50; real chat over WebSocket on the local stack answered "Trần Hưng Đạo sống vào thời vua nào?" in 19 s; headless browser: "/" opens search, "le loi" → Lê Thái Tổ → Enter scrolls to the card and opens the detail, arrows/Escape/no-result message, unknown-time person opens the list and detail, 360 px no overflow; timeline regression checks unchanged (159/159 gaps, hover 0 px shift, chip 18 hidden / 142 shown, no console errors).
- **Result:** PR for #60 and #61.

## 2026-12-02 · Owner report (chat does not scroll; add offer after a Google answer) → `/kessie-skills:proj build #63`
- **Request:** the chatbot does not scroll to the card when it finds the person in our data; when it answers from Google it should show the information and ask whether to add it, and on "yes" say the system does not allow that yet.
- **Decisions:** scrolling and the offer are business rules, so the agent enforces them in code at the final answer instead of trusting the 9B model: auto-scroll to the matched figure the answer names (score ≥ `chat.ragMinScore` or read with `get_figure`); offer text in `prompts/add-offer.txt`, appended after a successful non-dispute web answer; a reply matching `prompts/affirm.txt` right after the offer gets the existing fixed refusal (kept verbatim: "Hiện tại bạn chưa có quyền thêm hoặc sửa thông tin danh nhân.") without an LLM call. Found on the way: every web search failed (`gemini-2.5-flash` retired for new users → 404; Google Search grounding → 429 quota on the current key) and the model then answered from memory; fixed the model name (`gemini-3.1-flash-lite`), made search failures carry Google's message, and told the model not to answer from memory when the web fails. ChatAgent.md §1, §4 and CH-18–20 added at the owner's request.
- **Verified:** chat-service JUnit (AgentTest 19, PromptsTest 3) and search-service pytest 12 pass; real LLM on the local stack: "Nguyễn Trãi có công gì?" now emits `scroll_to` (auto-scroll; the model skipped it before), Lý Thường Kiệt and Võ Thị Sáu scroll; a person not in the dataset reaches "Đang tìm trên Google…", the 429 quota text is logged and the answer says the web could not be searched. Unverified end to end: the offer after a successful web answer (Gemini grounding quota exhausted; covered by unit tests).
- **Result:** PR for #63 (Refs: web path needs Gemini quota).
