# Acceptance: task 04 — embedding-service (issue #16)

## Locked files (agy must not edit)
| File | git hash-object |
|------|-----------------|
| services/embedding-service/tests/test_acceptance.py | 1b075e3276af2f720cda2df2a729aab55992466b |
| services/embedding-service/pyproject.toml | 719e1e0480cdc1179da6c03db0da80186cf417a9 |
| pyproject.toml | 86f4deb1598cd94f9b1bdc3c860530a7f0661921 |
| uv.lock | e9a03881a74d8aedc6c3c1ab27c05f60243270aa |

## Static checks
| ID | Command | Pass condition |
|----|---------|----------------|
| S1 | uv run --frozen --package embedding-service python -m compileall -q services/embedding-service/src | exit 0 |
| S2 | env -u CONFIG_FILE uv run --frozen --package embedding-service embedding-service | exit 1, one red line "Missing config: CONFIG_FILE …", no traceback |

## Tests
| ID | Command | Pass condition |
|----|---------|----------------|
| T1 | cd services/embedding-service && uv run --frozen pytest -q | exit 0, all pass (includes the real tiny-model test) |

## Review checks (Claude)
| ID | Check |
|----|-------|
| R1 | No defaults in code; every setting from config (host, port, model, dim, batch size, max texts, device, max payload) |
| R2 | Server starts listening only after the model is loaded and its dimension verified (healthcheck = PING) |
| R3 | Model errors → ERROR unavailable, logged without the input texts at INFO; never empty vectors |
| R4 | SIGTERM/SIGINT closes the server cleanly |

## Pre-delegation check
- T1 fails as expected: ModuleNotFoundError: No module named 'embedding_service.service'.

## Verified by: claude
