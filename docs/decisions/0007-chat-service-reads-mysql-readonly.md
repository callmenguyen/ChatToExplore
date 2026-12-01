# 0007. chat-service reads figures directly with a read-only MySQL user

- Status: Accepted (owner chose option a, 2026-12-01)
- Date: 2026-12-01 · Decision maker: project owner

## Context
The agent's RAG tools need figure data owned by `web`/`seeder`.

## Options
| Option | Pros | Cons |
|---|---|---|
| **a. Read-only DB user `chat_ro`** (chosen) | Fast, simple; MySQL enforces no writes | Shared database couples schema to two services |
| b. Ask `web` over TCP | Strict data ownership | More protocol messages and latency for a read-only, rarely-changing dataset |

## Decision
`chat-service` connects as `chat_ro` with `SELECT` on `figures`, `figure_embeddings`, `dataset_meta`
only. Schema changes to these tables must be checked against `chat-service` queries (noted in CLAUDE.md).

## Consequences
- Revisit when: figures become writable by users, or chat-service is deployed outside the private network.
