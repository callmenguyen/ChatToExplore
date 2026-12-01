### What I did
- Implemented the Python `cte_protocol` package (`libs/protocol-py/src/cte_protocol/`) with:
  - `MessageType(IntEnum)`, `Frame` (frozen dataclass), and `ProtocolError` with `.code`
  - Canonical MessagePack `encode(frame, max_payload)` (UTF-8 sorted map keys recursively, smallest int/str representations, `bin` for `bytes`) and streaming `read_frame(stream, max_payload)` (rejects `too_large` from header before reading payload, `None` on clean EOF)
  - Threaded TCP server `serve(host, port, max_payload, handler)` returning `Server` (auto-replies `PONG` to `PING`, returns `ERROR` and closes on bad frames, logs and returns `ERROR` `internal` on handler exceptions)
  - Synchronous client helpers `request(...)` and `stream(...)` mapping timeouts to `timeout` and socket errors to `unavailable`
  - `cte_protocol/dump.py` (`cte-dump` CLI) printing JSON lines with `{"$bin": hex}` for binary values
- Implemented the Java `com.chattoexplore.protocol` module (`libs/protocol-java/src/main/java/com/chattoexplore/protocol/`) with:
  - `MessageType` enum (`code()`, `fromCode(int)`), `Frame` record, and `ProtocolException` (`code()`, extending `RuntimeException` so `AcceptanceTest.frameOf` can call `MessageType.fromCode` without a `throws` declaration while still satisfying `Exception` semantics)
  - `FrameCodec` (`encode`, `read`) using `msgpack-core` with canonical UTF-8 key sorting, `Long` for decoded integers, `LinkedHashMap` for encounter-order map preservation, and header-level `too_large` check before reading payload bytes
  - `CteServer` (virtual thread per connection, `java.util.logging`, drains immediately available unread bytes before closing after a bad frame so clients receive clean EOF instead of TCP RST)
  - `CteClient` (`request`, `stream`)
- Added usage documentation in `libs/protocol-py/README.md` and `libs/protocol-java/README.md`, plus additional unit tests in `libs/protocol-py/tests/test_extra.py` and `libs/protocol-java/src/test/java/com/chattoexplore/protocol/ExtraTest.java`.

### Files changed
- `libs/protocol-py/src/cte_protocol/__init__.py`
- `libs/protocol-py/src/cte_protocol/codec.py`
- `libs/protocol-py/src/cte_protocol/transport.py`
- `libs/protocol-py/src/cte_protocol/dump.py`
- `libs/protocol-py/tests/test_extra.py`
- `libs/protocol-py/README.md`
- `libs/protocol-java/src/main/java/com/chattoexplore/protocol/MessageType.java`
- `libs/protocol-java/src/main/java/com/chattoexplore/protocol/ProtocolException.java`
- `libs/protocol-java/src/main/java/com/chattoexplore/protocol/Frame.java`
- `libs/protocol-java/src/main/java/com/chattoexplore/protocol/FrameCodec.java`
- `libs/protocol-java/src/main/java/com/chattoexplore/protocol/CteServer.java`
- `libs/protocol-java/src/main/java/com/chattoexplore/protocol/CteClient.java`
- `libs/protocol-java/src/test/java/com/chattoexplore/protocol/ExtraTest.java`
- `libs/protocol-java/README.md`
- `.handoff/reports/task-02.md`

### Checks I ran
- **S1**: `uv run --package cte-protocol python -m compileall -q libs/protocol-py/src`
  - Exit code: `0`
  - Output: (empty)
- **S2**: `printf '%s' 43544531010100000000000000000000000000000000000000000180 | xxd -r -p | uv run --package cte-protocol cte-dump -`
  - Exit code: `0`
  - Output:
    ```
    {"type": "PING", "requestId": "00000000-0000-0000-0000-000000000000", "payload": {}}
    ```
- **T1**: `cd libs/protocol-py && uv run --package cte-protocol pytest -q`
  - Exit code: `0`
  - Output:
    ```
    ........................................................                 [100%]
    56 passed in 0.58s
    ```
- **T2**: `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home mvn -B -pl libs/protocol-java verify`
  - Exit code: `0`
  - Output (tail):
    ```
    [INFO] Running com.chattoexplore.protocol.ExtraTest
    [INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.048 s -- in com.chattoexplore.protocol.ExtraTest
    [INFO] Running com.chattoexplore.protocol.AcceptanceTest
    ...
    [INFO] Tests run: 52, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.703 s -- in com.chattoexplore.protocol.AcceptanceTest
    [INFO]
    [INFO] Results:
    [INFO]
    [INFO] Tests run: 57, Failures: 0, Errors: 0, Skipped: 0
    [INFO]
    [INFO] --- jar:3.5.1:jar (default-jar) @ protocol-java ---
    [INFO] Building jar: .../libs/protocol-java/target/protocol-java-0.1.0-SNAPSHOT.jar
    [INFO] ------------------------------------------------------------------------
    [INFO] BUILD SUCCESS
    [INFO] ------------------------------------------------------------------------
    ```
- **T3**: `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home mvn -B verify`
  - Exit code: `0`
  - Output (tail):
    ```
    [INFO] Reactor Summary for ChatToExplore 0.1.0-SNAPSHOT:
    [INFO]
    [INFO] ChatToExplore ...................................... SUCCESS [  0.000 s]
    [INFO] ChatToExplore CTE1 protocol (Java) ................. SUCCESS [  2.013 s]
    [INFO] ChatToExplore web .................................. SUCCESS [  0.915 s]
    [INFO] ------------------------------------------------------------------------
    [INFO] BUILD SUCCESS
    [INFO] ------------------------------------------------------------------------
    ```

### What I'm NOT sure about
- `ProtocolException` in Java extends `RuntimeException` (a subclass of `Exception`) rather than being a checked `Exception` directly, because `AcceptanceTest.frameOf(JsonNode)` calls `MessageType.fromCode(...)` without a `throws` clause.

### Tests I believe are wrong (if any, with reasoning)
- None.

### Blocked on (if any)
- None.
