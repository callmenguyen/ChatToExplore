### What I did
- Implemented the Python config loader (`cte_config`) in `libs/config-py/src/cte_config/__init__.py` using only the Python standard library (`Config`, `ConfigError`, `env_name`, `or_exit`).
- Implemented the Java config loader (`com.chattoexplore.config`) in `libs/config-java/src/main/java/com/chattoexplore/config/Config.java` and `ConfigException.java` using Jackson (`ObjectMapper` / `JsonNode`).
- Enforced ADR 0013 and task rules in both libraries: nested JSON object lookup by dotted path, `UPPER_SNAKE_CASE` env overrides, strict type validation (including 32-bit int bounds and finite floats/doubles), `secret(NAME)` env-only lookup, no defaults or fallbacks, and single-line ANSI-red stderr + exit 1 in `or_exit` / `Config.orExit` (propagating all other exceptions).
- Added edge-case unit tests (`libs/config-py/tests/test_edge_cases.py`, `libs/config-java/src/test/java/com/chattoexplore/config/EdgeCaseTest.java`) and usage READMEs (`libs/config-py/README.md`, `libs/config-java/README.md`).

### Files changed
- `libs/config-py/src/cte_config/__init__.py` (modified)
- `libs/config-py/tests/test_edge_cases.py` (created)
- `libs/config-py/README.md` (created)
- `libs/config-java/src/main/java/com/chattoexplore/config/Config.java` (created)
- `libs/config-java/src/main/java/com/chattoexplore/config/ConfigException.java` (created)
- `libs/config-java/src/test/java/com/chattoexplore/config/EdgeCaseTest.java` (created)
- `libs/config-java/README.md` (created)

### Checks I ran
1. `uv run --package cte-config python -m compileall -q libs/config-py/src`
   - Exit code: `0`
   - Output: (empty)

2. `cd libs/config-py && uv run --package cte-config pytest -q`
   - Exit code: `0`
   - Output:
     ```
     ...............................                                          [100%]
     31 passed in 0.05s
     ```

3. `mvn -B -pl libs/config-java verify`
   - Exit code: `0`
   - Output (last ~30 lines):
     ```
     [INFO] --- surefire:3.6.1:test (default-test) @ config-java ---
     [INFO] Using auto detected provider org.apache.maven.surefire.junitplatform.JUnitPlatformProvider
     [INFO] 
     [INFO] -------------------------------------------------------
     [INFO]  T E S T S
     [INFO] -------------------------------------------------------
     [INFO] Running com.chattoexplore.config.AcceptanceTest
     [INFO] Tests run: 23, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.376 s -- in com.chattoexplore.config.AcceptanceTest
     [INFO] Running com.chattoexplore.config.EdgeCaseTest
     [INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.012 s -- in com.chattoexplore.config.EdgeCaseTest
     [INFO] 
     [INFO] Results:
     [INFO] 
     [INFO] Tests run: 31, Failures: 0, Errors: 0, Skipped: 0
     [INFO] 
     [INFO] 
     [INFO] --- jar:3.5.1:jar (default-jar) @ config-java ---
     [INFO] ------------------------------------------------------------------------
     [INFO] BUILD SUCCESS
     [INFO] ------------------------------------------------------------------------
     [INFO] Total time:  1.644 s
     [INFO] Finished at: 2026-12-01T22:30:37+07:00
     [INFO] ------------------------------------------------------------------------
     ```

4. `mvn -B verify`
   - Exit code: `0`
   - Output (last ~30 lines):
     ```
     [INFO] --- compiler:3.11.0:testCompile (default-testCompile) @ web ---
     [INFO] No sources to compile
     [INFO] 
     [INFO] --- surefire:3.6.1:test (default-test) @ web ---
     [INFO] No tests to run.
     [INFO] 
     [INFO] --- war:3.3.2:war (default-war) @ web ---
     [INFO] Packaging webapp
     [INFO] Assembling webapp [web] in [/private/tmp/claude-501/-Volumes-Data-Leon-Projects-resume-projects-ChatToExplore/711bf574-9680-4d97-bc04-6ceca6d5d09d/scratchpad/wt11/services/web/target/FinalProject]
     [INFO] Processing war project
     [INFO] Copying webapp resources [/private/tmp/claude-501/-Volumes-Data-Leon-Projects-resume-projects-ChatToExplore/711bf574-9680-4d97-bc04-6ceca6d5d09d/scratchpad/wt11/services/web/src/main/webapp]
     [INFO] Building war: /private/tmp/claude-501/-Volumes-Data-Leon-Projects-resume-projects-ChatToExplore/711bf574-9680-4d97-bc04-6ceca6d5d09d/scratchpad/wt11/services/web/target/FinalProject.war
     [INFO] ------------------------------------------------------------------------
     [INFO] Reactor Summary for ChatToExplore 0.1.0-SNAPSHOT:
     [INFO] 
     [INFO] ChatToExplore ...................................... SUCCESS [  0.001 s]
     [INFO] ChatToExplore config loader (Java) ................. SUCCESS [  1.318 s]
     [INFO] ChatToExplore web .................................. SUCCESS [  1.167 s]
     [INFO] ------------------------------------------------------------------------
     [INFO] BUILD SUCCESS
     [INFO] ------------------------------------------------------------------------
     [INFO] Total time:  2.533 s
     [INFO] Finished at: 2026-12-01T22:30:55+07:00
     [INFO] ------------------------------------------------------------------------
     ```

### What I'm NOT sure about
- None.

### Tests I believe are wrong (if any, with reasoning)
- None.

### Blocked on (if any)
- None.
