# Acceptance: task 03 — config loader libraries (issue #11, library part)

## Locked files (agy must not edit)
| File | git hash-object |
|------|-----------------|
| libs/config-py/tests/test_acceptance.py | 1cddbfc85bc4bfee6a17f565d7d6c6b02c4910ed |
| libs/config-py/pyproject.toml | f483ec1587fd43f458ee1270c130637bef2b81a4 |
| libs/config-java/src/test/java/com/chattoexplore/config/AcceptanceTest.java | 6e882740b4e613980924373308cd30eea46fc42b |
| libs/config-java/pom.xml | 1cf9630c8cfa573dbad30c54d8b56d6e8b85d4f9 |
| pom.xml | 23672250ac8350ca5807241eb442d74cd7a11979 |

## Static checks
| ID | Command | Pass condition |
|----|---------|----------------|
| S1 | uv run --package cte-config python -m compileall -q libs/config-py/src | exit 0 |

## Tests
| ID | Command | Pass condition |
|----|---------|----------------|
| T1 | cd libs/config-py && uv run --package cte-config pytest -q | exit 0, all pass |
| T2 | mvn -B -pl libs/config-java verify | exit 0, all pass |
| T3 | mvn -B verify | exit 0 |

## Review checks (Claude)
| ID | Check |
|----|-------|
| R1 | No default values anywhere in the loaders; no fallback paths |
| R2 | or_exit/orExit catch only ConfigError/ConfigException; everything else propagates |
| R3 | Secrets never appear in exception messages or logs |

## Pre-delegation check
- T1 fails as expected: ImportError (Config, ConfigError, env_name, or_exit missing).
- T2 fails as expected: cannot find symbol class Config / ConfigException.

## Verified by: claude
