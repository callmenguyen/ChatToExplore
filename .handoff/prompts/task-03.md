You are working on task 03 in .handoff/PLAN.md. Read that file first, then docs/decisions/0013-configuration.md
and the two acceptance test files (they define the exact API and messages).

## Task
Implement the config loader libraries (library part of GitHub issue #11).

Rules for both languages:
- `config.json` is a nested JSON object; keys are dotted paths (`web.db.host`).
- The environment overrides the file. The variable name for a key: split on dots, split camelCase words,
  join with `_`, uppercase (`protocol.maxPayloadBytes` -> `PROTOCOL_MAX_PAYLOAD_BYTES`).
- Env values are strings: int/long/float parsed; bool only `true`/`false` (case-insensitive); lists are
  comma-separated with whitespace trimmed.
- File values must already have the right JSON type (an int getter on a JSON bool or string is invalid; a
  string getter on an object/array is invalid; an int getter on a value outside 32-bit range is invalid).
- Missing, null or blank -> `Missing config: <key> (set it in <config file name>)`.
- `secret(NAME)` reads only the environment (never the file); missing/blank ->
  `Missing config: NAME (set it in .env)`. Secret values never appear in any message.
- Wrong type -> `Invalid config: <key> (expected <type>, set it in <config file name>)`, or when the value came
  from the environment `Invalid config: <key> (expected <type>, set it in env <VAR_NAME>)`.
- Missing file -> `Missing config file: <path>`; unparseable file -> `Invalid config file: <path> (<reason>)`.
- `or_exit(fn)` / `Config.orExit(supplier)`: run it; on ConfigError/ConfigException print exactly one line to
  stderr wrapped in ANSI red (`\x1b[31m` … `\x1b[0m`) and exit with status 1 (no traceback/stack trace).
  Any other exception propagates unchanged.
- No default values anywhere.

Python package `cte_config` (libs/config-py/src/cte_config/__init__.py exports `Config`, `ConfigError`
(attributes `key`, `file`), `env_name`, `or_exit`). `Config.load(path, env=None)` where env None means
`os.environ`; getters `str`, `int`, `float`, `bool`, `str_list`, `secret`. Standard library only.

Java module libs/config-java, package `com.chattoexplore.config`: `final class Config` with
`static Config load(Path, Map<String,String> env)`, `static String envName(String key)`,
`getString`, `getInt`, `getLong`, `getDouble`, `getBool`, `getStringList`, `secret`, and
`static <T> T orExit(Supplier<T>)`; `ConfigException extends RuntimeException` with `key()` and `file()`.
Use Jackson (already in the pom). Add short README.md files for both libraries (usage only).

## Scope
- You may edit/create: libs/config-py/src/, libs/config-py/README.md, libs/config-py/tests/ (new files only),
  libs/config-java/src/main/, libs/config-java/src/test/ (new files only), libs/config-java/README.md.
- Do not touch anything else. Do not run git commit, push, or reset. No new dependencies.

## Acceptance
The acceptance spec is .handoff/acceptance/task-03.md. The task is done when every check in it passes. Run those
commands yourself as you go. The locked files must not be modified in any way. If you believe a locked test is
wrong, stop and explain why in your report instead of changing it.

## When finished
Write your report to .handoff/reports/task-03.md using the report template in .handoff/PLAN.md.
