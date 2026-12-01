# Timeline — Module breakdown

> Status: **Approved 2026-12-01**. Final authority: `docs/RequirementsOutline.md` §3.1.

## 1. Capabilities
- A visitor sees every ruler and figure that has an anchor year, in chronological order, without logging in.
- A visitor tells ruler cards from figure cards at a glance (color + label).
- A visitor sees people without a usable date in the left "Chưa rõ thời điểm" list.
- A visitor scrolls continuously; more cards load before the end is reached; there are no page numbers.
- A returning visitor gets the already-loaded cards from the browser cache when the dataset is unchanged.
- The chat agent can scroll the page to any card, even one not loaded yet.

## 2. Screens
- **Center timeline**: a vertical axis with cards in one column. A year label (and a dot on the axis) starts
  each new anchor year. **Spacing follows time**: the gap above a card is ½ ruler-card height × (years since the
  previous card / 50), never less than a small minimum so cards never touch (owner request, #56).
- **Cards** are independent and show only a round portrait and the name. A ruler card is larger than a figure
  card, gold-edged, its portrait ringed in lacquer red; it is never a parent of figure cards. Title, reign, life
  years and short info open on hover or keyboard focus, over the cards below (the layout does not move);
  click/Enter opens the detail pane. "Truyền thuyết" badge on the card when legendary. The full name always
  shows (it wraps in a narrow column), never cut with an ellipsis.
- **Reign line (sub-timeline)**: each ruler has a thin line from its card (reign start) down to the position of
  its reign end, in a lane between the axis and the cards; overlapping reigns use separate lanes (up to 6 at once
  in the dataset). A figure born during a reign is pinned to that line by a short branch (the latest reign to
  have begun, when several overlap). Hovering or focusing a card highlights its reign very clearly in a colour used
  nowhere else (jade): a thick line with a halo, a wash over the whole reign span, the end year labelled
  ("Hết trị vì 1258"), its cards outlined; other reign lines dim (owner request, #58).
- **No image**: no image area at all (no placeholder); the name takes the space.
- **Motion**: the axis fills with the primary color up to the reading line (40% of the viewport); a sticky chip
  shows the year there and every reign in progress; between reigns there is no chip; cards reveal as they
  scroll in. None of it with `prefers-reduced-motion`.
- **"Chưa rõ thời điểm"**: a parent card with the count; its people are the same cards, hanging from it by tree
  lines, ½ ruler-card height apart. Clicking the parent card hides/shows them (the choice is kept). The column
  has no panel background. On ≤ 768 px it opens as an overlay sheet from the top bar.
- **States:** loading (skeleton cards), end of list ("Hết danh sách"), load error (message + "Thử lại"
  button, already-shown cards stay), empty dataset ("Chưa có dữ liệu").
- Cards are focusable and open the detail pane with Enter; images have `alt` = name.

## 3. Flows
### 3.1. First load
1. Page asks the server for the dataset version.
2. If the browser cache holds that version, render cached chunks immediately; otherwise clear the cache.
3. Fetch the first chunk if not cached; render; fetch the unknown list.
### 3.2. Infinite scroll
1. When the last rendered card comes within one viewport of the bottom, request the next chunk with
   the cursor of the last card.
2. Append and cache the chunk. Stop when the server says there is no next chunk.
### 3.3. Scroll to a card (chat action)
1. Receive `scroll_to {figureId, anchorYear}`.
2. If the card is in the unknown list, scroll the sidebar to it; else load chunks (from cache, then
   server) until the card is rendered.
3. `scrollIntoView` the card (smooth, centered) and highlight it for 2 s.
### 3.4. Search by name (top bar)
1. "Tìm kiếm" in the top bar (or `/` anywhere outside a text field) opens a search box; on a phone it is an
   icon button.
2. After a short pause in typing, ask `GET /api/figures/search?q=`; only the answer to the newest query is shown.
   Each result shows portrait, name, and kind with the same years the card shows (never an estimated year).
3. Arrows move through results, Enter or a click chooses, Escape closes and returns focus to the button.
4. Choosing a result runs flow 3.3 for that card, then opens its detail pane.

## 4. Fixed business rules
- **Anchor year:** rulers → `reign_start`; figures → `birth_year_estimated`; `NULL` → unknown list.
- **Order:** `anchor_year` ascending; ties: rulers before figures, then `id` ascending. The server is
  the only place that orders; the client never re-sorts.
- **Year display:** negative years shown as `|n| TCN`; unknown part as `?` (`? – 179 TCN`);
  `century` precision as `Thế kỷ XV`; `circa` prefixed with `khoảng`; `estimated` years are **not** shown
  as facts on the card (the card shows the real known years; the estimate is only used for placement).
- **Reign display:** multiple reigns shown as given in the source (`1619–1643, 1649–1662`); placement uses
  the first reign start.
- **Chunk size:** from `config.json` (`timeline.chunkSize`); no default in code.
- **Cache:** IndexedDB, keyed by dataset version; a different version clears all cached chunks and the
  unknown list. Cache is only an optimization: correctness never depends on it.

## 5. Data contract (read API, served by `web`)
| Endpoint | Response |
|---|---|
| `GET /api/dataset-version` | `{ "version": 7 }` |
| `GET /api/figures?after=<year>:<id>&limit=<n>` | `{ "items": [CardDTO], "next": "<year>:<id>" \| null }`; no `after` = from the start |
| `GET /api/figures/unknown` | `{ "items": [CardDTO] }` (all, small) |
| `GET /api/figures/search?q=<text>` | `{ "items": [CardDTO] }`: `name`, `birth_name` or `other_names` contains `q`, ignoring case and accents (đ = d); names starting with `q` first, then other name matches, then alias-only matches; ties in timeline order; at most `timeline.searchMaxResults` |

`CardDTO`: `id, kind (ruler|figure), name, title, imageThumbUrl, birthYear, deathYear, yearPrecision,
reignStart, reignEnd, reignText, anchorYear, shortInfo, legendary`.

- `limit` above `timeline.maxChunkSize` (config) → 400. Malformed cursor → 400.
- `q` missing, blank or longer than `timeline.searchMaxQueryChars` → 400. `%` and `_` in `q` are literal. Search
  answers are not cached (open-ended keys; a scan of ~650 rows takes milliseconds).
- Schema changes: see `docs/modules/DataPipeline.md` §5 (single `figures` table).

## 6. Upgrades and limits
- Dataset version bump (new crawl, future edits) invalidates every client cache on next visit.
- Search matches names only (no filters by dynasty, century or category).

## 7. Acceptance criteria
| Code | Scenario | Expected |
|---|---|---|
| TL-01 | Visitor opens `/` without logging in | Timeline renders; first chunk visible |
| TL-02 | Seeded dataset, scroll to the end | All 147 rulers and every figure with an anchor year appear exactly once, in the fixed order |
| TL-03 | Ruler and figure with the same anchor year | Ruler card comes first; ruler card color differs from figure card |
| TL-04 | Trần Thái Tông card | Shows portrait + name; its hover/focus panel shows `Trị vì: 1225 – 1258` and `Sinh 1218 – mất 1277`; placed at 1225 |
| TL-05 | Kinh Dương Vương card | On the timeline at 2879 TCN with "Truyền thuyết" badge |
| TL-06 | Âu Cơ (legendary, non-ruler, no dates) | In the left list, not on the timeline |
| TL-07 | Figure with source date `?–1427` | Card shows `? – 1427`; placed by estimated birth year |
| TL-08 | Reload with unchanged dataset version | Cached chunks render without refetching them (network shows only the version request until scrolling past cached chunks) |
| TL-09 | Dataset version changes between visits | Old cache cleared; cards refetched |
| TL-10 | Chunk request fails (server down) | Error message + "Thử lại"; shown cards stay; retry resumes from the same cursor; no duplicates |
| TL-11 | `limit` too large or malformed cursor | 400 with message; no data |
| TL-12 | Chat sends `scroll_to` for a card not yet loaded | Chunks load until the card exists; page scrolls to it and highlights it |
| TL-13 | Chat sends `scroll_to` for an unknown-list person | Sidebar scrolls to and highlights the entry |
| TL-14 | Width 360 px | No horizontal overflow; sidebar opens as overlay |
| TL-15 | Card has no image | No image area and no placeholder; the name takes the space |
| TL-16 | Pointer over (or focus on) any card | Details open over the cards below; layout below does not move; click opens the detail pane |
| TL-17 | Consecutive cards Δ years apart | Gap = max(min gap, ½ ruler-card height × Δ / 50); no indent, cards independent |
| TL-18 | Scrolling | Axis fills to the reading line; inside a reign a sticky chip shows the year and every reign in progress, between reigns no chip; cards reveal on entry; no motion with `prefers-reduced-motion` |
| TL-19 | Click the "Chưa rõ thời điểm" card | Its tree-linked child cards hide/show; choice kept on reload |
| TL-20 | Trần Thái Tông (1225–1258) and figures born 1226–1258 | A reign line runs from his card to the 1258 position; those figures are pinned to it; overlapping reigns use separate lanes |
| TL-21 | Hover/focus a card on a reign | Reign line thick and jade with a halo, reign span washed, end year labelled, its cards outlined; other lines dim |
| TL-22 | Long name (timeline or "Chưa rõ thời điểm") | Full name visible, no ellipsis; at 360 px it wraps between words, never letter by letter |
| TL-23 | Search "le loi", Enter | One result "Lê Thái Tổ · Trị vì: 1428 – 1433" (birth name Lê Lợi); its card is scrolled into view and the detail pane opens |
| TL-24 | Search "hung dao" / "khong co ai ten nay" / "%" | Trần Hưng Đạo / "Không tìm thấy …" message / only names that contain a literal % |
| TL-25 | Search a "Chưa rõ thời điểm" person | Result says "Chưa rõ thời điểm" or "Truyền thuyết"; choosing it opens the list and the detail pane |
| TL-26 | 360 px, search open | Top bar fits on one row with no horizontal scroll; the results panel fits the screen and opens above the side sheets |

## 8. Handover
- Read servlets + DAO with unit tests (cursor parsing, ordering), integration test against MySQL
  (Testcontainers), JS unit tests for year formatting and cache versioning, Playwright check of TL-01,
  TL-08, TL-12 run locally.
- Report what was verified in a real browser and what was not.
