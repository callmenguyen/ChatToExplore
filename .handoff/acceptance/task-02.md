# Acceptance: task 02 — CTE1 protocol libraries (issue #12)

## Locked files (agy must not edit)
| File | git hash-object |
|------|-----------------|
| docs/protocol.md | 7658cf857b62089612a106af3df264e27b81640b |
| libs/protocol-test-vectors/vectors.json | 79dd63183ad76fb1bb16bf78e9666fc548b329fb |
| libs/protocol-test-vectors/generate.py | 3df683d93af47c260e2877802b3ba002b899e981 |
| libs/protocol-py/tests/test_acceptance.py | fbb9afe7457568591f78a226840bbfb362a8db1f |
| libs/protocol-py/pyproject.toml | 4b4261348556e3d8a34bbcaa2099e0c562faca7d |
| libs/protocol-java/src/test/java/com/chattoexplore/protocol/AcceptanceTest.java | 1eb2c3c4192631b1c0497529374bf64be9289da7 |
| libs/protocol-java/pom.xml | 2a7030bdd16d36d87c97569510286c45d4b01554 |
| pom.xml | 71695a710c1b930147d701ead6204d1eb9c366cb |

## Static checks
| ID | Command | Pass condition |
|----|---------|----------------|
| S1 | uv run --package cte-protocol python -m compileall -q libs/protocol-py/src | exit 0 |
| S2 | printf '%s' 43544531010100000000000000000000000000000000000000000180 \| xxd -r -p \| uv run --package cte-protocol cte-dump - | exit 0, prints one JSON line with "type": "PING" |

## Tests
| ID | Command | Pass condition |
|----|---------|----------------|
| T1 | cd libs/protocol-py && uv run --package cte-protocol pytest -q | exit 0, all pass |
| T2 | mvn -B -pl libs/protocol-java verify | exit 0, all tests pass |
| T3 | mvn -B verify | exit 0 (whole aggregator, no regressions) |

## Review checks (Claude, by reading the code)
| ID | Check |
|----|-------|
| R1 | No default values in library code (maxPayload, timeouts, host/port are always parameters) |
| R2 | too_large is detected from the header before any payload byte is read |
| R3 | Servers handle each connection on its own thread (Java: virtual threads) and never stop accepting after a bad frame; handler exceptions are logged and become ERROR internal |
| R4 | Canonical encoding: map keys sorted by UTF-8 bytes recursively; smallest int/str forms; bin for byte[]/bytes |

## Pre-delegation check
- T1 fails as expected: ImportError: cannot import name 'Frame' from 'cte_protocol'.
- T2 fails as expected: cannot find symbol class Frame / CteServer / ProtocolException.
- No benchmarks.

## Verified by: claude
