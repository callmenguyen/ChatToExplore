You are working on task 01 in .handoff/PLAN.md. Read that file first for context, then read
docs/modules/DataPipeline.md (sections 3.1 and 4 are the rules you implement) and
tools/crawler/src/crawler/model.py (the fixed interface).

## Task
Implement the dataset crawler package `crawler` in tools/crawler/src/crawler/ (GitHub issue #13):
- `crawler/dates.py`: `parse_life(text) -> LifeDates`, `parse_reign(text) -> Reign`,
  `estimate(life) -> tuple[int | None, Precision]`, `merge_life(csv_life, wd_birth, wd_death) -> tuple[LifeDates, list[str]]`.
  Raise ValueError for unparseable cells.
- `crawler/pipeline.py`: `run(rulers_csv, figures_csv, client, out_dir, overrides, current_year) -> RunResult`.
  Reads both CSVs (UTF-8 with BOM), source keys are `nguyen_thu:<STT>` (rulers file) and `danh_nhan:<STT>`
  (figures file) regardless of the file names. Builds Records, merges Wikidata, applies overrides
  (JSON object keyed by source_key; an override for an unresolved row resolves it; unknown keys fail),
  estimates birth years, validates, and only then writes `figures.json` (array of Record dicts with all
  fields, null for missing, ensure_ascii=False, indent=2, trailing newline, rulers then figures in STT order)
  and `crawl-report.md` (summary counts, unresolved rows with reasons, conflicts, warnings) into out_dir.
  On any ValidationError or client exception, nothing is written. Rulers are always kept (even when
  unresolved); unresolved figures are dropped unless an override resolves them. Rulers whose dynasty
  contains "truyền thuyết" and whose life cell gives no year are `legendary`.
  Figures: short_info = CSV "Mô tả". Rulers: short_info = Wikipedia summary cut at a sentence boundary to
  <= 200 chars. detail_md capped at 12 000 chars. other_names = aliases joined with "; " (None if empty).
- `crawler/wiki.py`: `HttpWikiClient` implementing the WikiClient protocol with httpx against the
  MediaWiki API (vi.wikipedia.org: resolve title incl. redirects, page summary, lead + main sections as
  Markdown), Wikidata `wbgetentities` (P569/P570 with precision -> exact/circa/century, P19 label in
  Vietnamese, aliases in Vietnamese, P18 image) and Commons `imageinfo` (url, 320px thumb, file page,
  Artist and LicenseShortName from extmetadata, HTML stripped). Generic User-Agent
  "ChatToExplore-crawler/0.1 (educational project)". Rate limit <= 5 requests/s. Cache every HTTP
  response on disk under tools/crawler/.cache/ so reruns are offline and deterministic; a `refresh`
  flag bypasses it. Page/item not found -> return None. Network/HTTP errors -> raise (never return
  placeholder data).
- `crawler/cli.py`: `main(argv=None)` for the `crawl` script: options --rulers, --figures, --overrides,
  --out (defaulting to the repo's data/sources/*.csv, data/overrides.json if present, and data/),
  --only <comma-separated source keys> (crawl just those rows, print them, write nothing),
  --dry-run (run everything, print the summary, write nothing), --refresh.
- You may add your own unit tests (e.g. tests/test_wiki.py with recorded JSON fixtures under
  tests/fixtures/http/) — they do not count toward acceptance but must pass.

## Scope
- You may edit/create: tools/crawler/src/crawler/ (except model.py), tools/crawler/tests/ (new files only),
  tools/crawler/README.md.
- Do not touch anything else. Do not run git commit, push, or reset. Do not call the live network in tests.
- Do not run the full live crawl (that is a separate task).

## Acceptance
The acceptance spec is .handoff/acceptance/task-01.md. The task is done when every check in it passes.
Run those commands yourself to check your work as you go. The locked files listed there must not be
modified in any way. If you believe a locked test is wrong, stop and explain why in your report instead
of changing it.

## When finished
Write your report to .handoff/reports/task-01.md using the report template in .handoff/PLAN.md. If you
get blocked, still write the report and say where you got stuck.
