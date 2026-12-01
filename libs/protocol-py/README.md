# cte-protocol (Python)

Python codec, threaded TCP server, synchronous client helpers, and `cte-dump` CLI for the CTE1 protocol (`docs/protocol.md`).

## Usage

### Encode and decode frames

```python
import io
import uuid
from cte_protocol import Frame, MessageType, encode, read_frame

frame = Frame(MessageType.SEARCH_REQ, uuid.uuid4(), {"query": "Lê Lợi"})
wire = encode(frame, max_payload=65536)
decoded = read_frame(io.BytesIO(wire), max_payload=65536)
```

### Server

```python
from cte_protocol import Frame, MessageType, serve

def handle(frame, send):
    if frame.type == MessageType.SEARCH_REQ:
        send(Frame(MessageType.SEARCH_RES, frame.request_id, {"text": "...", "sources": []}))

server = serve("127.0.0.1", 9000, max_payload=65536, handler=handle)
# server.port holds the bound port (useful when port=0)
server.close()
```

### Client

```python
import uuid
from cte_protocol import Frame, MessageType, request, stream

reply = request("127.0.0.1", 9000, Frame(MessageType.PING, uuid.uuid4(), {}), max_payload=65536, timeout=5.0)

for frame in stream(
    "127.0.0.1",
    9000,
    Frame(MessageType.CHAT_SUBMIT, uuid.uuid4(), {"username": "u", "text": "hi", "history": []}),
    max_payload=65536,
    timeout=10.0,
):
    print(frame.type, frame.payload)
```

### Debugging CLI (`cte-dump`)

```sh
uv run --package cte-protocol cte-dump capture.bin
cat capture.bin | uv run --package cte-protocol cte-dump -
```
