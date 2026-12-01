You are working on task 05 in .handoff/PLAN.md. Read that file first, then docs/modules/DataPipeline.md §3.3 and §5,
db/migrations/*.sql (the schema), docs/protocol.md (EMBED_REQ/EMBED_RES), docs/configuration.md,
libs/protocol-py/README.md, libs/config-py/README.md and services/seeder/tests/test_acceptance.py (exact API).

## Task
Implement the seeder (GitHub issue #17) in services/seeder/src/seeder/:

- `core.py`:
  - `COLUMNS`: tuple of the 26 `figures` data columns in schema order (source_key … wikidata_id; NOT id/anchor_year).
  - `SeedError(Exception)`; `SeedResult` dataclass (status "seeded"|"unchanged", version, inserted, updated, deleted, embedded).
  - `embedding_text(record, max_chars) -> str`: deterministic text built from name, other_names, title, dynasty,
    period, category, reign_text, short_info, then detail_md, joined with newlines, skipping empty parts, cut to
    max_chars.
  - `seed(connect, figures_path, embedder, *, model, embed_max_chars) -> SeedResult` where `connect()` returns a new
    pymysql connection (autocommit off):
    1. Read and validate the JSON (array of objects whose keys are exactly COLUMNS; unique source_key) → SeedError
       naming the problem/key before touching the DB.
    2. SHA-256 of the file bytes equals `dataset_meta.sha256` → return status "unchanged" with no writes.
    3. Load current rows (all COLUMNS by source_key) and the stored embedding model per figure. A record needs an
       embedding when it is new, when its embedding_text changed, when it has no embedding, or when the stored model
       != `model`.
    4. Call `embedder.embed(texts)` for those records BEFORE any write; `EmbeddingUnavailable` → SeedError with the
       message (nothing written).
    5. One transaction: `INSERT … ON DUPLICATE KEY UPDATE` every new/changed record (ids stay stable), delete rows
       whose source_key vanished, upsert their embeddings (`vector`, `model`), upsert `dataset_meta` (id 1, sha256,
       version = old + 1 or 1). Roll back and raise SeedError on any error. Count inserted/updated/deleted/embedded.
- `embed.py`: `EmbeddingUnavailable(Exception)`; `TcpEmbedder(host, port, *, timeout, max_payload, batch_size, model,
  dim)` with `embed(texts) -> list[bytes]`: EMBED_REQ in batches of batch_size via `cte_protocol.request`; any
  ProtocolError, ERROR reply, wrong model or wrong dim → EmbeddingUnavailable whose message includes host:port and
  what went wrong ("model …" / "dim …").
- `main.py` `main()`: `or_exit` around `Config.from_environment()` and settings: `seeder.figuresFile` (relative to the
  directory of config.json), `seeder.db.host`, `seeder.db.port`, `seeder.db.name`, `seeder.db.user`, secret
  `DB_APP_RW_PASSWORD`, `seeder.embedding.host`, `seeder.embedding.port`, `seeder.embedding.timeoutSeconds`,
  `seeder.embedding.batchSize`, `seeder.embedding.model`, `seeder.embedding.dim`, `seeder.embedding.maxChars`,
  `protocol.maxPayloadBytes`. Run `seed`; print one summary line; on SeedError print one red line
  `Seed failed: <reason>; nothing changed` and exit 1 (no traceback).
- `services/seeder/README.md`; add the `seeder.*` keys to docs/configuration.md's key table (do NOT edit config.json).

## Scope
- You may edit/create: services/seeder/src/, services/seeder/README.md, services/seeder/tests/ (new files only),
  docs/configuration.md (key table rows only).
- Do not touch anything else. Do not run git commit, push, or reset. No new dependencies.

## Acceptance
The acceptance spec is .handoff/acceptance/task-05.md. The task is done when every check in it passes (tests need
Docker; it is running). The locked files must not be modified in any way. If you believe a locked test is wrong, stop
and explain why in your report instead of changing it.

## When finished
Write your report to .handoff/reports/task-05.md using the report template in .handoff/PLAN.md.
