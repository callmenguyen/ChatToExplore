# Review: task 02 — CTE1 protocol libraries (#12)

| Check | Result | Measured |
|---|---|---|
| Locked hashes (8 files) | pass | all match |
| S1 compileall | pass | exit 0 |
| S2 cte-dump | pass | `{"type": "PING", "requestId": "00000000-…", "payload": {}}` |
| T1 pytest protocol-py | pass | 56 passed |
| T2 protocol-java | pass | 52 tests, 0 failures |
| T3 mvn -B verify | pass | BUILD SUCCESS (57 tests) |
| R1 no defaults | pass | maxPayload/timeouts/host/port are parameters |
| R2 too_large from header | pass | checked before reading payload (codec.py:148, FrameCodec.java:96) |
| R3 per-connection threads | pass | Java virtual threads; Python threads; handler errors → ERROR internal |
| R4 canonical encoding | pass | byte-identical to vectors in both languages |

Notes: `ProtocolException` is unchecked (agy's choice, forced by the locked test's `frameOf`); accepted.
Python accept loop retries `OSError` silently — minor, revisit when services log properly (#16/#25).

Verdict: **passed**.
