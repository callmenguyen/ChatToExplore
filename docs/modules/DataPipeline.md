# Data pipeline — Module breakdown

> Status: **Approved 2026-12-01**. Final authority: `docs/RequirementsOutline.md` §3.4.

## 1. Capabilities
- A maintainer runs one command to crawl both source CSVs into `data/figures.json` and
  `data/crawl-report.md`.
- Rows the crawler cannot resolve are listed with the reason; fixes go into `data/overrides.json`
  (proposed by sub-agents, spot-checked by the owner) and win over crawled values.
- At deploy, the seeder loads the dataset into MySQL, computes embeddings, and bumps the dataset
  version, only when the data changed.

## 2. Users and entry points
- `uv run crawl` in `tools/crawler/` (options: `--only <row ids>`, `--dry-run`, `--refresh`).
- `seeder` container in Docker Compose (runs once, exits 0).

## 3. Flows
### 3.1. Crawl
1. Read `data/sources/nguyen_thu.csv` (→ rulers) and `data/sources/danh_nhan.csv` (→ figures).
2. For each row: resolve the Wikipedia title from the URL → Wikidata item → birth/death dates with
   precision, image, birthplace, aliases; Wikipedia summary → short info; lead + main sections →
   detail text (Markdown); image metadata (author, license) from Wikimedia Commons.
3. Merge with CSV values (rules §4), apply `data/overrides.json`, estimate birth year, validate.
4. Write `data/figures.json` (sorted by stable key) and `data/crawl-report.md`.
### 3.2. Review
1. Sub-agents read the report's unresolved rows and propose entries for `data/overrides.json`, each
   with a source URL.
2. The owner spot-checks; the overrides file is committed with the dataset.
### 3.3. Seed
1. Apply DB migrations (Flyway).
2. Compute the SHA-256 of `figures.json`; equal to the stored hash → exit 0 without changes.
3. Otherwise, in one transaction: upsert all records by `source_key`, delete records whose key vanished,
   store the hash, increment `dataset_version`.
4. Request embeddings from `embedding-service` for new/changed records and store them.

## 4. Fixed business rules
- **Stable key:** `source_key` = `<csv>:<STT>` (e.g. `nguyen_thu:55`). Wikipedia URLs are **not** unique
  (18 Hùng kings share one page).
- **Kind:** every row of `nguyen_thu.csv` → `ruler`; every row of `danh_nhan.csv` → `figure`.
- **Years:** integers; negative = BCE (`258 TCN` → `-258`); allowed range −3000 … current year.
- **Merging CSV and Wikidata:** the more precise value wins; equal precision and different values → CSV
  wins and the conflict is listed in the report; overrides beat both.
- **Reign:** parsed from the CSV "Trị vì" column only; multiple reigns → `reign_start` = first start,
  `reign_end` = last end, original text kept in `reign_text`.
- **Year precision and estimated birth year** (`birth_year_estimated`):

  | Source information | `year_precision` | `birth_year_estimated` |
  |---|---|---|
  | Exact birth year (`1218–1277`) | `exact` | birth year |
  | `c.240` / "khoảng" | `circa` | that year |
  | Century only (`thế kỷ XV`) | `century` | first year of the century + 30 (`1430`) |
  | Death year only (`?–1427`) | `estimated` | death year − 60 |
  | `truyền thuyết` | `legendary` | NULL for figures (→ unknown list); rulers still anchored by reign |
  | Nothing usable | `unknown` | NULL |
- **Validation (crawl fails, nothing written):** missing name; death < birth; year out of range; any
  ruler without `reign_start`; ruler count ≠ number of rows in `nguyen_thu.csv`; duplicate `source_key`.
- **Warnings (report only):** reign outside lifetime; missing image; short info missing.
- **Text limits:** `short_info` ≤ 200 chars (cut at sentence boundary); `detail_md` ≤ 12 000 chars.
- **Politeness:** generic User-Agent, ≤ 5 requests/s, HTTP responses cached on disk under
  `tools/crawler/.cache/` (git-ignored) so reruns are idempotent and offline-capable.
- **Licensing:** each record keeps `wiki_url`, `wikidata_id`, image author/license/source URL.

## 5. Data contract (MySQL, replaces `figures`, `user_figures`, `flags`)
| Field | Type | Constraint | Note |
|---|---|---|---|
| `figures.id` | BIGINT | PK | |
| `figures.source_key` | VARCHAR(40) | unique, not null | stable key |
| `figures.kind` | ENUM('ruler','figure') | not null | |
| `figures.name` | VARCHAR(150) | not null | display name (temple name for rulers) |
| `figures.birth_name`, `other_names` | VARCHAR(255) | null | |
| `figures.title` | VARCHAR(60) | null | Vua, Chúa, Tiết độ sứ, Chủ tịch nước |
| `figures.dynasty`, `period`, `category` | VARCHAR(150) | null | from CSV columns |
| `figures.birth_year`, `death_year` | INT | null | negative = BCE |
| `figures.year_precision` | ENUM(...) | not null | §4 |
| `figures.birth_year_estimated` | INT | null | |
| `figures.reign_start`, `reign_end` | INT | null; not null for rulers | |
| `figures.reign_text` | VARCHAR(80) | null | |
| `figures.anchor_year` | INT | generated: ruler → reign_start, figure → birth_year_estimated | indexed with `(anchor_year, kind, id)` |
| `figures.hometown` | VARCHAR(150) | null | |
| `figures.short_info` | VARCHAR(200) | null | |
| `figures.detail_md` | TEXT | null | FULLTEXT with `name`, `other_names`, `short_info` |
| `figures.image_url`, `image_thumb_url`, `image_source_url` | VARCHAR(500) | null | |
| `figures.image_author`, `image_license` | VARCHAR(255) | null | |
| `figures.wiki_url` | VARCHAR(500) | null | |
| `figures.wikidata_id` | VARCHAR(20) | null | |
| `figure_embeddings.figure_id` | BIGINT | PK, FK → figures | |
| `figure_embeddings.vector` | BLOB | not null | 1024 float32 (bge-m3) |
| `figure_embeddings.model` | VARCHAR(60) | not null | |
| `dataset_meta.version` | INT | single row | bumped on change |
| `dataset_meta.sha256` | CHAR(64) | | of `figures.json` |

- Collation `utf8mb4_0900_ai_ci` (accent-insensitive search).
- Migrations: Flyway SQL files; `database.sql` and the runtime schema-creation code are removed.

## 6. Upgrades and limits
- Old databases are not migrated: v1 starts from a fresh schema.
- Re-crawling can change records; the seeder's version bump invalidates all caches.

## 7. Acceptance criteria
| Code | Scenario | Expected |
|---|---|---|
| DP-01 | Run crawler on both CSVs | `figures.json` has 147 rulers + one record per figure row not marked unresolved; report lists the rest with reasons |
| DP-02 | Run crawler twice with cache | Byte-identical output |
| DP-03 | 18 Hùng kings sharing one URL | 18 distinct records, all `legendary`, each with its own reign |
| DP-04 | `Lê Thần Tông` with two reigns | `reign_start=1619`, `reign_end=1662`, `reign_text="1619–1643, 1649–1662"` |
| DP-05 | `Triệu Đà` `c.240–137 TCN` | `birth_year=-240`, `circa`, `death_year=-137` |
| DP-06 | `thế kỷ XV` only | `century`, estimated 1430 |
| DP-07 | `?–1427` | `estimated`, estimated 1367 |
| DP-08 | Row with death < birth (fixture) | Crawl fails with row id; nothing written |
| DP-09 | Row 126 (no Wikipedia URL) | Listed in report as unresolved, or resolved via override |
| DP-10 | Override for a row | Override values win over CSV and Wikidata |
| DP-11 | Seeder on empty DB | All records loaded, embeddings stored, `dataset_version` = 1 |
| DP-12 | Seeder again, same file | No writes; version unchanged |
| DP-13 | Seeder with a changed file | Version +1; changed records updated; vanished keys deleted |
| DP-14 | Embedding service down during seed | Seeder exits non-zero with a clear message; previous data and version unchanged |

## 8. Handover
- Unit tests for date parsing, merging, estimation, validation (fixtures, no network); a recorded-HTTP
  test for one row; seeder integration test with Testcontainers.
- The committed `figures.json`, `overrides.json`, `crawl-report.md`, and a note of what the owner spot-checked.
