# 0004. Inter-service protocol: framed binary TCP

- Status: Accepted (2026-12-01)
- Date: 2026-12-01 · Decision maker: project owner

## Context
The owner keeps binary TCP between services ("nostalgic" stack) but wants it standardized and
documented. Today each command has its own ad-hoc `writeUTF` sequence, duplicated DTOs, and no versioning.
Java and Python must both speak it.

## Options for the payload (the frame header is binary in every option)
| Option | Pros | Cons |
|---|---|---|
| **MessagePack payload** (recommended) | Truly binary and compact; schema-less so fields can be added without breaking old readers; mature libs (`msgpack-core`/`jackson-dataformat-msgpack`, Python `msgpack`) | One dependency per language; not human-readable on the wire |
| JSON payload | Readable, debuggable | Binary only in the header; weaker "binary protocol" story |
| Hand-written binary fields (current style) | Most nostalgic, zero deps | Two hand-written codecs per message type; every field change breaks compatibility |

## Decision
Frame = `magic "CTE1" (4 B) | version (1 B) | type (1 B) | flags (1 B) | request id (16 B UUID) |
payload length (4 B, big-endian, ≤ config max) | payload (MessagePack map)`.
- Message types: `SUBMIT`, `EVENT`, `DONE`, `ERROR`, `SEARCH_REQ/RES`, `EMBED_REQ/RES`, `PING/PONG`.
- Chat: `web` opens one connection per chat request and keeps it open; `chat-service` streams `EVENT`
  frames (status, action) and ends with `DONE` or `ERROR`.
- Unknown magic/version/type or oversize length → `ERROR` frame and close.
- Spec in `docs/protocol.md`; shared **test vectors** (hex dumps) verified by both codecs in CI.

## Consequences
- Gain: one documented, versioned format; cross-language tests catch drift.
- Lose: debugging needs a decoder (a small CLI dump tool in `libs/protocol-py`).
- Revisit when: a service needs a public API (then expose HTTP at the edge, keep TCP inside).
