# 0009. Data pipeline: Python crawler, Flyway container, Python seeder

- Status: Accepted (2026-12-01)
- Date: 2026-12-01 · Decision maker: project owner

## Context
DataPipeline module: crawl Wikipedia/Wikidata from two CSVs; migrate the schema; load data and embeddings at deploy.

## Options for migrations + seeding
| Option | Pros | Cons |
|---|---|---|
| **Official `flyway/flyway` image for migrations + Python seeder (uv)** (recommended) | Migrations are plain SQL run by a standard tool; seeder reuses the crawler's models and `libs/protocol-py` for embeddings | Two one-shot containers |
| Java seeder with embedded Flyway | One container, Java everywhere | Duplicates the record model in Java; more code |
| Runtime schema creation in `web` (current) | No extra container | Hidden side effects at startup; no migration history |

## Decision
- `tools/crawler`: Python (uv, `httpx`), Wikidata `wbgetentities` + MediaWiki API + Commons `imageinfo`,
  on-disk HTTP cache, deterministic output.
- `migrate` service: `flyway/flyway` with `db/migrations/V*.sql`, runs before the seeder.
- `seeder` service: Python, idempotent by file SHA-256 (DataPipeline §3.3).

## Consequences
- Revisit when: the seed must run without Python in the image set.
