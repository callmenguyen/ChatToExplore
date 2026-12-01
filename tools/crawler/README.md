# ChatToExplore Dataset Crawler

Builds `data/figures.json` and `data/crawl-report.md` from `data/sources/nguyen_thu.csv` and `data/sources/danh_nhan.csv` using Vietnamese Wikipedia, Wikidata, and Wikimedia Commons.

## Usage

Settings (paths, User-Agent, rate limit, retries, cache) live in `config.json` → `crawler.*`
([docs/configuration.md](../../docs/configuration.md)); the crawler finds the file through `CONFIG_FILE`.

```bash
export CONFIG_FILE="$PWD/config/config.json"           # from the repository root
uv run --package crawler crawl --help
uv run --package crawler crawl --only nguyen_thu:4,danh_nhan:4   # crawl and print those rows; writes nothing
uv run --package crawler crawl --dry-run                         # full run, print the summary; writes nothing
uv run --package crawler crawl                                   # write data/figures.json + data/crawl-report.md
uv run --package crawler crawl --refresh                         # ignore the HTTP cache
```

`--rulers`, `--figures`, `--overrides`, `--out` override the configured paths.

## Behaviour

- Every HTTP response is cached under `crawler.cacheDir`, so reruns are offline and deterministic.
- 429/5xx and `maxlag`/`ratelimited` API errors are retried up to `crawler.maxRetries` times, waiting `Retry-After`;
  any other API error stops the run (never treated as "page not found"). Nothing is written when a run fails.
- Rules for dates, estimation, conflicts and overrides: `docs/modules/DataPipeline.md` §4.

## Tests

```bash
cd tools/crawler && uv run --package crawler pytest -q
```
