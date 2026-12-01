# Acceptance: task 01 — dataset crawler (issue #13)

## Locked files (agy must not edit)
| File | git hash-object |
|------|-----------------|
| tools/crawler/src/crawler/model.py | 20d6560c3ab8805ec8cd961f84745f64b0b87f69 |
| tools/crawler/tests/test_dates.py | 8a444f41de8b71db6aee61541d17377d56242406 |
| tools/crawler/tests/test_pipeline.py | 5380c00a9ba068eea23bcdf5faf0e97b84a9f0d1 |
| tools/crawler/tests/fixtures/rulers.csv | 50afa78b5c82cfc7c60365be7e66d8ce4707f893 |
| tools/crawler/tests/fixtures/figures.csv | f3158e5e904b7d54b99af019fc990fe531aed60f |
| tools/crawler/tests/fixtures/rulers_bad_dates.csv | 8180c53c352b541ca749daaebeeb71f9e33254ec |
| tools/crawler/pyproject.toml | 713e466759a8b2d7d739f48c91eb720a5c98e8d7 |

## Static checks
| ID | Command | Pass condition |
|----|---------|----------------|
| S1 | uv run --package crawler python -m compileall -q tools/crawler/src | exit 0 |
| S2 | uv run --package crawler crawl --help | exit 0, documents --dry-run, --only, --refresh |

## Tests
| ID | Command | Pass condition |
|----|---------|----------------|
| T1 | cd tools/crawler && uv run --package crawler pytest -q tests/test_dates.py tests/test_pipeline.py | exit 0, all pass |
| T2 | cd tools/crawler && uv run --package crawler pytest -q | exit 0 (agy's own extra tests also pass) |

## Review checks (Claude, by reading the code)
| ID | Check |
|----|-------|
| R1 | HttpWikiClient: generic User-Agent (no personal data), <= 5 requests/s, on-disk cache under tools/crawler/.cache/ keyed by request; --refresh bypasses the cache |
| R2 | No swallowed exceptions returning placeholder data; network errors propagate; "page not found" returns None |
| R3 | No hardcoded defaults for paths that the CLI should take as arguments (CLI defaults to the repo's data/ paths are allowed: they are CLI arguments, not app config) |

## Pre-delegation check
- T1 fails as expected: ModuleNotFoundError: No module named 'crawler.pipeline' / 'crawler.dates' (model.py imports fine).
- No benchmarks (offline batch tool).

## Verified by: claude
