# ChatToExplore — Requirements Outline

> Status: **Approved 2026-12-01**. Source of truth for product behavior; the agent proposes,
> the owner approves. When another document (prompt, module breakdown, issue) disagrees, this file wins.
> Last updated: 2026-12-01. Background: `docs/IdeaBrief.md` (approved 2026-12-01).

## 1. Goals and scope

- **Users:** visitors (no account) browsing Vietnamese history; logged-in learners using the chatbot;
  reviewers running the project locally.
- **Problem:** see *when* historical figures lived relative to each other and who ruled at the time,
  and ask questions answered from a curated dataset.
- **Platform:** desktop-first web app (works on mobile widths ≥ 360 px), run with Docker Compose.
- **Project type:** B (multi-user web, reduced) + C (internal services) + G (data pipeline).
- **In scope v1 (modules):**
  1. **Timeline** — `docs/modules/Timeline.md`
  2. **Figure detail** — `docs/modules/FigureDetail.md`
  3. **Chat agent** — `docs/modules/ChatAgent.md`
  4. **Data pipeline** — `docs/modules/DataPipeline.md`
  5. **Platform** (accounts, services, protocol, cache, config, deploy, CI) — `docs/modules/Platform.md`
- **Out of scope v1:** user add/edit of figures and image upload (kept in code, **locked**); timeline
  region coloring and parallel-regime branches (Nam–Bắc triều, Trịnh–Nguyễn); LLM deployment;
  Kubernetes/cloud deploy; native LLM tool calling; multi-language UI.

## 2. Navigation and layout

- Single page (`/`), three zones:
  - **Left sidebar — "Chưa rõ thời điểm"**: figures with no usable date.
  - **Center — timeline**: ruler and figure cards in chronological order, infinite scroll.
  - **Right — detail pane**: opens when a card is clicked; closed by default.
- **Chat**: a floating button opens a chat panel. Visitors see a login prompt instead of the input.
- **Header**: app name, login/register or the user's name + logout.
- Screens ≤ 768 px: sidebar and detail pane become full-screen overlays opened from the header / a card.
- **UI language:** Vietnamese for all visible text. Years before the Common Era are shown as
  `<n> TCN`. Docs and code: English.

## 3. Modules (summary — details and AC in `docs/modules/`)

### 3.1. Timeline
- Every person from the rulers source list is a **ruler card ("thẻ nguyên thủ")**, in a distinct color,
  placed at their **reign start**, regardless of their historical merit. Legendary rulers (Hùng kings)
  are on the timeline with a "Truyền thuyết" badge.
- Every other person is a **figure card ("thẻ danh nhân")**, placed at their **estimated birth year**.
- People with no usable date are listed in the left sidebar, not on the timeline.
- Cards are compact: image, name, years, short info; ruler cards also show reign years.
- The list loads by infinite scroll (no page numbers) and is cached in the browser until the dataset
  version changes.

### 3.2. Figure detail
- Clicking a card opens the right pane with the full record: names, years with precision, reign,
  dynasty/period, hometown, detailed text, image with attribution, and source links.
- Add/edit/delete controls are visible but **disabled** ("Tính năng đang tạm khóa"); the matching
  endpoints reject every request.

### 3.3. Chat agent
- Logged-in users chat with a text-ReAct agent. Tools: search our figure dataset (keyword + semantic),
  read a figure, Google Search (when our data has no match or the user says it is wrong), and scroll the
  timeline to a figure.
- Requests to add or edit figures get a fixed refusal.
- Answers and frontend actions are pushed over WebSocket. Requests go through the existing request
  queue; a full queue is reported, never silently dropped.

### 3.4. Data pipeline
- A crawler builds `data/figures.json` from the two source CSVs (`data/sources/`) using Wikipedia and
  Wikidata, plus a crawl report of unresolved rows and conflicts. Unresolved rows are fixed through a
  review file, spot-checked by the owner.
- A seeder loads the dataset into MySQL at deploy, computes embeddings, and bumps the dataset version.
  Running it twice changes nothing.

### 3.5. Platform
- Services: `web` (Servlet/JSP + WebSocket), `chat-service` (Java), `search-service` (Python),
  `embedding-service` (Python, `BAAI/bge-m3`), `seeder` (one-shot), MySQL, Redis.
- Services talk over a documented binary TCP protocol (`docs/protocol.md`).
- All non-secret config in `config.json`, secrets in `.env`; missing config stops the service at
  startup with a clear colored message naming the key and file.
- `docker compose up` on a clean machine brings everything up, seeded.

## 4. Accounts and sessions

- Register (username, full name, password ≥ 6 chars), open to anyone. Passwords stored hashed (BCrypt).
- Login creates a server session (HttpOnly cookie); logout ends it.
- Accounts only unlock the chat. No settings, no notifications in v1.

## 5. Data and permissions

- **Figures are shared, read-only data** owned by the project; no user owns a figure. Nobody can write
  figures through the app in v1 (locked feature). Per-user figure lists are removed.
- **Chat history** belongs to one user; the backend never returns another user's history.
- Deletion: none in v1 (no user-facing delete). Dataset updates replace records by stable key.
- New accounts start with an empty chat; the timeline is the same for everyone.

## 6. Quality and acceptance

- Unit tests for business rules (year estimation, ordering, ReAct parsing, protocol framing, cache keys);
  integration tests for DB/Redis access (Testcontainers); a browser check of the main flows
  (Playwright, run locally — not in CI without owner approval).
- Each module is accepted against its AC table in `docs/modules/`.
- CI runs build + unit/integration tests for every service on every PR.

## 7. Current limitations (roadmap candidates)

- Moderated contribution workflow (users propose additions/edits; editors approve) — unlocks the
  locked add/edit feature and must invalidate the client cache via the dataset version.
- Timeline region coloring by ruler; parallel branches for Nam–Bắc triều and Trịnh–Nguyễn.
- LLM endpoint is a temporary URL (owner's Colab tunnel); chat is unavailable when it is down.
- Single chat worker (one LLM request at a time) by design of the request queue.

## Glossary

| Term | Meaning |
|---|---|
| Ruler card (thẻ nguyên thủ) | Card for anyone in `nguyen_thu.csv` (kings, lords, military governors, heads of state) |
| Figure card (thẻ danh nhân) | Card for anyone in `danh_nhan.csv` |
| Anchor year | The year a card is placed at: reign start for rulers, estimated birth year for figures |
| Estimated birth year | Birth year used for placement; exact when known, otherwise derived by fixed rules |
| Year precision | `exact`, `circa`, `century`, `estimated`, `legendary`, `unknown` |
| Unknown list | Left sidebar of people with no anchor year |
| Dataset version | Number bumped whenever figure data changes; keys every cache |
| Chunk | One infinite-scroll batch of cards, fetched by cursor |
| Cursor | `(anchor_year, id)` of the last card received |
| ReAct step | One Thought → Action → Observation cycle of the agent |
| Tool | An action the agent may call: `search_figures`, `get_figure`, `web_search`, `scroll_to` |
| Frontend action | A server-pushed instruction to the page, e.g. scroll to a card |

## Decision history

| Date | Decision | Reason | Impact (AC, old data) |
|---|---|---|---|
| 2026-12-01 | Re-scope: curated, preloaded dataset replaces user-added figures; add/edit locked | Data quality and a full timeline are the core value | `user_figures` and `flags` tables dropped; existing per-user figures are not migrated |
| 2026-12-01 | Rulers placed by reign start; all rulers included regardless of merit | Rulers define the periods of the timeline | — |
| 2026-12-01 | Chatbot becomes text ReAct + hybrid RAG + Google Search, WebSocket push | LLM server lacks native tool calling; polling removed | `figure_flag` state machine removed |
| 2026-12-01 | Requirements Outline and the five module breakdowns approved (Timeline, FigureDetail, ChatAgent, DataPipeline, Platform) | Owner review | Baseline AC: TL-01…15, FD-01…12, CH-01…17, DP-01…14, PF-01…15 |
| 2026-12-01 | ADRs 0002–0013 accepted: Java 21, MessagePack payload over framed TCP, Flyway container + Python seeder | Owner review of architecture | Platform.md: Java 17 → 21, seeder language fixed to Python |
