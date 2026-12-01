# Review: task 05 — seeder (#17)

Implemented by **Claude**: agy returned `RESOURCE_EXHAUSTED (429): Individual quota reached` (resets in ~167 h).

| Check | Result | Measured |
|---|---|---|
| Locked hashes | pass | all match (test file re-locked after a fixture fix, below) |
| S1 compileall | pass | exit 0 |
| S2 no CONFIG_FILE | pass | one red line, exit 1 |
| T1 pytest (MySQL 8.4 container) | pass | 9 passed |
| R1 embed before txn, one txn | pass | `core.seed` |
| R2 parameterized SQL | pass | values always bound; only column names are interpolated from the fixed `COLUMNS` tuple |
| R3 no defaults | pass | `seeder.*` + `DB_APP_RW_PASSWORD` |
| R4 stable ids | pass | `INSERT … ON DUPLICATE KEY UPDATE` by `source_key` (DP-13 asserts ids unchanged) |

Test change: the fixture split migration SQL on `;` before removing comments; `V2__db_users.sql` has a `;` inside a
comment. Fixed (comments stripped first), re-ran the pre-delegation check, hash updated in the acceptance spec.

Verdict: **passed**.
