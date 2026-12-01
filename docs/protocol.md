# ChatToExplore inter-service protocol (CTE1)

Status: normative for every internal TCP connection (`web` ↔ `chat-service`, `chat-service` ↔ `search-service`,
`chat-service`/`seeder` ↔ `embedding-service`, every service → `secret-registry-service`).
Decision: [ADR 0004](decisions/0004-binary-tcp-protocol.md).
Reference codecs: `libs/protocol-java`, `libs/protocol-py`, `libs/protocol-go`. Shared test vectors:
`libs/protocol-test-vectors/vectors.json`.

## 1. Frame

All integers are big-endian. One frame = a fixed 27-byte header followed by the payload.

| Offset | Size | Field | Value |
|---:|---:|---|---|
| 0 | 4 | magic | ASCII `CTE1` (`43 54 45 31`) |
| 4 | 1 | version | `1` |
| 5 | 1 | type | message type (§2) |
| 6 | 1 | flags | `0` (reserved; receivers reject non-zero) |
| 7 | 16 | request id | UUID, 16 raw bytes (RFC 4122 byte order) |
| 23 | 4 | payload length | unsigned, `0 … maxPayload` |
| 27 | n | payload | MessagePack **map** with string keys |

- `maxPayload` comes from each service's config (`protocol.maxPayloadBytes`); there is no built-in default.
- **Canonical encoding:** encoders write map keys sorted by their UTF-8 bytes (recursively) and use the
  smallest MessagePack representation for integers and strings; byte arrays use the `bin` family.
  All reference codecs produce identical bytes for the same frame (checked by the shared vectors).
- An empty payload is the empty map (`0x80`, length 1); length 0 is invalid.

## 2. Message types

| Code | Name | Direction | Payload |
|---:|---|---|---|
| `0x01` | `PING` | any → any | `{}` |
| `0x02` | `PONG` | reply to PING | `{}` |
| `0x0F` | `ERROR` | reply | `{code: str, message: str}` |
| `0x10` | `CHAT_SUBMIT` | web → chat | `{username: str, text: str, history: [{role: "user"\|"assistant", content: str}]}` |
| `0x11` | `CHAT_EVENT` | chat → web | `{event: "status", text: str}` · `{event: "action", type: "scroll_to", figureId: int, anchorYear: int\|nil}` |
| `0x12` | `CHAT_DONE` | chat → web | `{markdown: str, sources: [{title: str, url: str}]}` |
| `0x20` | `SEARCH_REQ` | chat → search | `{query: str}` |
| `0x21` | `SEARCH_RES` | search → chat | `{text: str, sources: [{title: str, url: str}]}` |
| `0x30` | `EMBED_REQ` | → embedding | `{texts: [str]}` |
| `0x31` | `EMBED_RES` | embedding → | `{dim: int, model: str, vectors: [bin]}` — each vector is `dim` little-endian float32, L2-normalized |
| `0x40` | `REGISTRY_GET` | → secret-registry | `{key: str}` — a key from `config.json` `secretRegistry.keys` |
| `0x41` | `REGISTRY_VALUE` | secret-registry → | `{key: str, value: str\|nil, updatedAt: str\|nil}` — nil when never set; `updatedAt` is UTC ISO-8601 |

Every reply carries the request id of the request it answers.

## 3. Flows

- **Request/response** (`PING`, `SEARCH_REQ`, `EMBED_REQ`, `REGISTRY_GET`): client connects, sends one request, reads one reply
  (`PONG`/`*_RES` or `ERROR`), closes. A connection may carry several sequential requests.
- **Chat stream:** `web` opens a connection per chat request and sends `CHAT_SUBMIT`; `chat-service` replies with
  zero or more `CHAT_EVENT` frames and ends with exactly one `CHAT_DONE` or `ERROR`, then closes.
- **Timeouts:** every client sets connect and read timeouts from config; a timeout is reported to the caller as
  error code `timeout` (never as an empty result).

## 4. Errors

`ERROR.code` values:

| Code | When | Connection |
|---|---|---|
| `bad_magic` | first 4 bytes are not `CTE1` | closed after the ERROR frame |
| `bad_version` | version ≠ 1 | closed |
| `bad_flags` | flags ≠ 0 | closed |
| `unknown_type` | type not in §2 | closed |
| `too_large` | payload length > `maxPayload` | closed (payload is not read) |
| `bad_payload` | length 0, or payload is not a MessagePack map with string keys, or trailing bytes | closed |
| `bad_request` | payload map misses a required field or has the wrong type, or names an unknown registry key | stays open |
| `forbidden` | the peer is not one of the key's `readers` (secret-registry-service, ADR 0018) | stays open |
| `busy` | chat queue full | closed after reply |
| `in_flight` | user already has a pending chat request | closed after reply |
| `unavailable` | an upstream (LLM, Gemini, model) failed or timed out, or the secrets file cannot be decrypted | closed after reply |
| `agent_failed` | the chat agent could not finish: the LLM broke the ReAct format twice in one step, or `chat.maxSteps` was reached | closed after reply |
| `internal` | unexpected server error | closed after reply |
| `truncated` | stream ended in the middle of a frame (reader-side only; nothing can be sent back) | already closed |

An ERROR frame sent for a header problem uses the all-zero request id when the header's id could not be read.
A server never crashes or stops accepting connections because of a bad frame.

## 5. Debugging

`uv run --package cte-protocol cte-dump <file|->` decodes a captured byte stream into one JSON line per frame.

## 6. Browser ↔ web: WebSocket `/ws/chat`

Not CTE1: JSON text messages between the chat panel and `web` (ChatAgent §3.1, §5).

- **Handshake:** the `Origin` header must be one of `web.allowedOrigins` (else HTTP 403, PF-08); without a logged-in
  session the socket is accepted and closed at once with code **4401** (CH-02).
- **Browser → web:** `{type: "ask", text: str}`. Anything else → `error` `bad_request`. A second `ask` on the same
  socket before the answer → `error` `in_flight` (chat-service also enforces one request per user).
- **web → browser:**

| `type` | Fields | From |
|---|---|---|
| `history` | `messages: [{role: "user"\|"assistant", content}]` — the last `web.chat.displayTurns` turns of this user | sent once after the handshake |
| `status` | `text` | `CHAT_EVENT` status |
| `action` | `action: "scroll_to"`, `figureId`, `anchorYear: int\|null` | `CHAT_EVENT` action |
| `answer` | `markdown`, `sources: [{title, url}]` | `CHAT_DONE`; the turn is then saved to `chat_messages` |
| `busy` | — | `ERROR busy` |
| `error` | `code`, `message` | any other `ERROR`, or chat-service unreachable (`unavailable`) |

Only an `answer` is saved (question + answer in one transaction; web sources appended as a "Nguồn:" list).
