You are working on task 02 in .handoff/PLAN.md. Read that file first for context, then read
docs/protocol.md completely — it is the normative spec you implement — and the two acceptance test files.

## Task
Implement the CTE1 protocol libraries (GitHub issue #12) in Java and Python. Both must produce byte-identical
frames for libs/protocol-test-vectors/vectors.json.

### Python package `cte_protocol` (libs/protocol-py/src/cte_protocol/), exported from `cte_protocol/__init__.py`:
- `MessageType(IntEnum)` with the §2 names and codes.
- `Frame` — frozen dataclass `(type: MessageType, request_id: uuid.UUID, payload: dict)`.
- `ProtocolError(Exception)` with a `.code` attribute (the §4 codes, plus `truncated`, `timeout`, `unavailable`).
- `encode(frame, max_payload) -> bytes` (canonical encoding per §1; raises ProtocolError("too_large")).
- `read_frame(stream, max_payload) -> Frame | None` — reads exactly one frame from a binary file-like object;
  returns None on clean EOF before the first byte; raises ProtocolError with the right code otherwise.
- `serve(host, port, max_payload, handler) -> Server` — threaded TCP server started in the background;
  `Server.port` (actual bound port, port 0 = ephemeral), `Server.close()`. `handler(frame, send)` is called per
  frame; PING is answered with PONG by the server itself. Bad frames -> ERROR frame with the code, then close.
  Handler exceptions -> ERROR `internal` with the request id, connection closed, server keeps running.
- `request(host, port, frame, max_payload, timeout) -> Frame` and
  `stream(host, port, frame, max_payload, timeout) -> Iterator[Frame]` (yields until CHAT_DONE or ERROR,
  inclusive). Timeouts -> ProtocolError("timeout"); connection refused/reset -> ProtocolError("unavailable").
- `cte_protocol/dump.py` with `main()` for the `cte-dump` script: reads a file path or `-` (stdin) and prints one
  JSON line per frame `{"type": "<NAME>", "requestId": "<uuid>", "payload": {...}}` (bytes as {"$bin": hex}).

### Java module `libs/protocol-java`, package `com.chattoexplore.protocol`:
- `enum MessageType` with `code()` and `static fromCode(int)` (throws ProtocolException "unknown_type").
- `record Frame(MessageType type, UUID requestId, Map<String, Object> payload)`. Payload values: String,
  Long (Integer accepted on encode), Boolean, null, byte[], List<Object>, Map<String, Object>.
  Decoded integers are Long; decoded maps preserve encounter order.
- `class ProtocolException extends Exception` with `String code()`.
- `final class FrameCodec` with `static byte[] encode(Frame, int maxPayload)` and
  `static Frame read(InputStream, int maxPayload)` (null on clean EOF). Use msgpack-core (already in the pom).
- `CteServer.start(String host, int port, int maxPayload, Handler handler)` returning an AutoCloseable
  server with `port()`; `Handler` is a functional interface `void handle(Frame frame, Consumer<Frame> send) throws Exception`.
  Same behaviour as the Python server; one virtual thread per connection; log with java.util.logging.
- `CteClient.request(host, port, frame, maxPayload, Duration timeout)` and
  `CteClient.stream(host, port, frame, maxPayload, Duration timeout, Consumer<Frame> onFrame)`.
- Add a short libs/protocol-java/README.md and libs/protocol-py/README.md (usage only).

## Scope
- You may edit/create: libs/protocol-py/src/, libs/protocol-py/README.md, libs/protocol-py/tests/ (new files only),
  libs/protocol-java/src/main/, libs/protocol-java/src/test/ (new files only), libs/protocol-java/README.md.
- Do not touch anything else. Do not run git commit, push, or reset. No new dependencies.

## Acceptance
The acceptance spec is .handoff/acceptance/task-02.md. The task is done when every check in it passes.
Run those commands yourself to check your work as you go. The locked files listed there must not be modified
in any way. If you believe a locked test or a vector is wrong, stop and explain why in your report instead of
changing it.

## When finished
Write your report to .handoff/reports/task-02.md using the report template in .handoff/PLAN.md. If you get
blocked, still write the report and say where you got stuck.
