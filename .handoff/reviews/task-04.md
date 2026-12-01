# Review: task 04 — embedding-service (#16)

| Check | Result | Measured |
|---|---|---|
| Locked hashes (4 files) | pass | all match |
| S1 compileall | pass | exit 0 |
| S2 no CONFIG_FILE | pass | one red line `Missing config: CONFIG_FILE …`, no traceback |
| T1 pytest | pass | 24 passed (incl. real `stsb-bert-tiny` model test) |
| R1 no defaults | pass | all settings from `embedding.*` + `protocol.maxPayloadBytes` |
| R2 listen after model load + dim check | pass | `serve` called after `verify_dimension` |
| R3 model errors | pass | ERROR `unavailable`; log has request id and count, never the texts |
| R4 signals | pass | SIGTERM/SIGINT → server.close() |

agy finished the code and tests but hit its quota before writing its report (no `reports/task-04.md`); this review is
from Claude's own runs and code reading.

Verdict: **passed**.
