# Acceptance: task 05 — seeder (issue #17)

## Locked files (agy must not edit)
| File | git hash-object |
|------|-----------------|
| services/seeder/tests/test_acceptance.py | 68a483bc807032380c86ca48882d1a0259971fe8 |
| services/seeder/pyproject.toml | 4cd2ad28e1022a0fc9d49b90abd26b9ed8530230 |
| pyproject.toml | 7590488c38176aec1d925f43f4a7532142de5c6f |
| uv.lock | 583bb96e9eea530100a6f6a5e29cd47e077f0e2d |
| db/migrations/V1__schema.sql | 6f040fbf798459d63ccd2223263ef85f7872ba7f |
| db/migrations/V2__db_users.sql | 40f6058ae4ab365b4ac659362185bd0936a5ddfb |

## Static checks
| ID | Command | Pass condition |
|----|---------|----------------|
| S1 | uv run --frozen --package seeder python -m compileall -q services/seeder/src | exit 0 |
| S2 | env -u CONFIG_FILE uv run --frozen --package seeder seed | exit 1, one red line naming CONFIG_FILE, no traceback |

## Tests
| ID | Command | Pass condition |
|----|---------|----------------|
| T1 | cd services/seeder && uv run --frozen pytest -q | exit 0, all pass (Docker required) |

## Review checks (Claude)
| ID | Check |
|----|-------|
| R1 | Embeddings fetched before the write transaction; all writes (upsert, delete, embeddings, dataset_meta) in ONE transaction, rolled back on any error |
| R2 | Parameterized SQL only; no string-built values |
| R3 | No defaults; every setting from config; password via secret DB_APP_RW_PASSWORD |
| R4 | Upsert keeps figure ids stable (ON DUPLICATE KEY UPDATE by source_key) |

## Pre-delegation check
- T1 fails as expected: ModuleNotFoundError: No module named 'seeder.core'.

## Verified by: claude
