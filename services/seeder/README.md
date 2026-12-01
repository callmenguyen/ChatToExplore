# seeder

Loads `data/figures.json` (from `tools/crawler`) into MySQL and stores a bge-m3 embedding per figure
(DataPipeline §3.3). Runs once per deploy after the `migrate` (Flyway) step and once embedding-service is healthy.

- Same file as last time (SHA-256 in `dataset_meta`) → exits 0 without writing.
- Otherwise: validates the file, asks embedding-service for vectors of new/changed figures **first**, then in one
  transaction upserts by `source_key` (ids stay stable), deletes vanished rows, writes embeddings and bumps
  `dataset_version`. Any failure → one red line `Seed failed: …; nothing changed`, exit 1.

Settings: `seeder.*`, `protocol.maxPayloadBytes` in `config.json`, secret `DB_APP_RW_PASSWORD` ([docs/configuration.md](../../docs/configuration.md)).

```bash
export CONFIG_FILE="$PWD/config/config.json"        # from the repository root; export .env secrets first
uv run --package seeder seed
cd services/seeder && uv run pytest -q        # needs Docker (MySQL 8.4 via Testcontainers)
```
