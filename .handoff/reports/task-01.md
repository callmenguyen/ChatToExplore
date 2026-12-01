### What I did
Implemented the `crawler` package in `tools/crawler/src/crawler/` for task 01 (issue #13):
- `crawler/dates.py`: implemented `parse_life`, `parse_reign`, `estimate`, and `merge_life` following `docs/modules/DataPipeline.md` §4 (including BCE `TCN` handling, `c.` / `khoảng`, Roman-numeral centuries, `truyền thuyết`, multiple reigns, precision-based CSV/Wikidata merging, and conflict reporting).
- `crawler/pipeline.py`: implemented `run()` to read both UTF-8-BOM CSVs (`nguyen_thu:<STT>` and `danh_nhan:<STT>`), fetch via `WikiClient`, merge Wikidata, apply overrides, estimate birth years, validate all dataset rules (raising `ValidationError` before any writes), and write deterministic `figures.json` and `crawl-report.md`.
- `crawler/wiki.py`: implemented `HttpWikiClient` using `httpx` against `vi.wikipedia.org` (redirect resolution, summary, lead + main sections as Markdown, `wikibase_item`), `www.wikidata.org` (`wbgetentities` for `P569`/`P570` with precision, `P19` Vietnamese label, `vi` aliases, `P18`), and `commons.wikimedia.org` (`imageinfo` with 320px thumb and HTML-stripped `Artist` / `LicenseShortName`). Enforces generic `User-Agent`, `<= 5 req/s` (`0.2s` min interval), disk cache under `tools/crawler/.cache/` with `refresh` bypass, `None` on missing page/item, and raises on HTTP/network errors.
- `crawler/cli.py`: implemented `main(argv=None)` for `crawl` with `--rulers`, `--figures`, `--overrides`, `--out`, `--only`, `--dry-run`, and `--refresh`.
- Added offline unit tests in `tools/crawler/tests/test_wiki.py` (with recorded JSON fixtures under `tools/crawler/tests/fixtures/http/`) and `tools/crawler/tests/test_cli.py`, plus `tools/crawler/README.md`.

### Files changed
- `tools/crawler/src/crawler/dates.py` (created)
- `tools/crawler/src/crawler/pipeline.py` (created)
- `tools/crawler/src/crawler/wiki.py` (created)
- `tools/crawler/src/crawler/cli.py` (created)
- `tools/crawler/tests/test_wiki.py` (created)
- `tools/crawler/tests/test_cli.py` (created)
- `tools/crawler/tests/fixtures/http/wiki_tran_thai_tong.json` (created)
- `tools/crawler/tests/fixtures/http/wd_q4.json` (created)
- `tools/crawler/tests/fixtures/http/wd_p19_thai_binh.json` (created)
- `tools/crawler/tests/fixtures/http/commons_tran_thai_tong.json` (created)
- `tools/crawler/README.md` (created)

### Checks I ran
1. `uv run --package crawler python -m compileall -q tools/crawler/src`
   - Exit code: `0`
   - Output: (empty)
2. `uv run --package crawler crawl --help`
   - Exit code: `0`
   - Output:
```
usage: crawl [-h] [--rulers RULERS] [--figures FIGURES]
             [--overrides OVERRIDES] [--out OUT] [--only ONLY] [--dry-run]
             [--refresh]

Crawl Wikipedia, Wikidata, and Commons to build figures.json and crawl-
report.md.

options:
  -h, --help            show this help message and exit
  --rulers RULERS       Path to the rulers CSV (default:
                        data/sources/nguyen_thu.csv)
  --figures FIGURES     Path to the figures CSV (default:
                        data/sources/danh_nhan.csv)
  --overrides OVERRIDES
                        Path to overrides JSON (default: data/overrides.json
                        if present)
  --out OUT             Output directory for figures.json and crawl-report.md
                        (default: data/)
  --only ONLY           Comma-separated source keys to crawl and print without
                        writing output files
  --dry-run             Run the full pipeline and print summary without
                        writing output files
  --refresh             Bypass the on-disk HTTP cache and re-fetch from the
                        network
```
3. `cd tools/crawler && uv run --package crawler pytest -q tests/test_dates.py tests/test_pipeline.py`
   - Exit code: `0`
   - Output:
```
...........................................................              [100%]
59 passed in 0.04s
```
4. `cd tools/crawler && uv run --package crawler pytest -q`
   - Exit code: `0`
   - Output:
```
.....................................................................    [100%]
69 passed in 0.09s
```
5. `git hash-object tools/crawler/src/crawler/model.py tools/crawler/tests/test_dates.py tools/crawler/tests/test_pipeline.py tools/crawler/tests/fixtures/rulers.csv tools/crawler/tests/fixtures/figures.csv tools/crawler/tests/fixtures/rulers_bad_dates.csv tools/crawler/pyproject.toml`
   - Exit code: `0`
   - Output: all 7 hashes match `.handoff/acceptance/task-01.md`.

### What I'm NOT sure about
- `HttpWikiClient` was tested against recorded JSON fixtures via `httpx.MockTransport` rather than live Wikipedia/Wikidata/Commons endpoints (per task scope).

### Tests I believe are wrong (if any, with reasoning)
None.

### Blocked on (if any)
None.
