# Review: task 01 — dataset crawler (#13)

| Check | Result | Measured |
|---|---|---|
| Locked hashes (7 files) | pass | all match |
| S1 compileall | pass | exit 0 |
| S2 crawl --help | pass | documents --dry-run, --only, --refresh |
| T1 acceptance tests | pass | 59 passed |
| T2 all crawler tests | pass | 69 passed (agy) → 76 after Claude's follow-ups |
| R1 UA / rate limit / cache | pass after fix | see below |
| R2 no swallowed errors | pass after fix | API error objects (HTTP 200 + `error`) were treated as "page not found" and cached |
| R3 no defaults | pass after fix | client/CLI had code defaults (interval, timeout, cache dir, paths) |

Claude follow-ups (tests first): `WikiSettings` from `config.json` → `crawler.*`; retries on 429/5xx/maxlag honouring
`Retry-After`; `WikiApiError` for other API errors (never cached); CLI reads paths from config, flags override.
`tools/crawler/pyproject.toml` (locked during the task) gained the `cte-config` dependency after acceptance.

Live probe: Wikidata answers 429 to a User-Agent without contact info and 200 with one → owner decision pending on
the `crawler.userAgent` value before the full crawl (#14).

Offline run over the real CSVs (no network): all 643 rows parse; 147 rulers kept with reign anchors.

Verdict: **passed** (with Claude follow-ups).
