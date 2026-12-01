# Review: task 03 — config loader libraries (#11)

| Check | Result | Measured |
|---|---|---|
| Locked hashes (5 files) | pass | all match |
| S1 compileall | pass | exit 0 |
| T1 pytest config-py | pass | 31 passed (35 after Claude added `from_environment` tests) |
| T2 config-java | pass | 31 tests, 0 failures |
| T3 mvn -B verify | pass | BUILD SUCCESS |
| R1 no defaults | pass | none in either loader |
| R2 or_exit scope | pass | catches only ConfigError/ConfigException |
| R3 secrets not in messages | pass | messages carry the variable name only |

Claude added afterwards (own tests first): `Config.fromEnvironment` / `Config.from_environment` reading `CONFIG_FILE`.

Verdict: **passed**.
