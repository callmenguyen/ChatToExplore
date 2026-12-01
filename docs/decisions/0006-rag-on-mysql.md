# 0006. Hybrid RAG on MySQL with a local bge-m3 service

- Status: Accepted (2026-12-01)
- Date: 2026-12-01 · Decision maker: project owner

## Context
About 640 records; must stay on MySQL (owner). Need keyword matching (accent-insensitive Vietnamese) and
semantic matching. MySQL 8 has no vector index.

## Options
| Option | Pros | Cons |
|---|---|---|
| **MySQL FULLTEXT + embeddings in MySQL, cosine in memory, RRF merge** (recommended) | One database; ~640 × 1024 floats ≈ 2.6 MB in RAM, brute force < 1 ms; simple | Does not scale to millions (not needed) |
| Redis vector search | Already running Redis | Second source of truth for figures; Redis stays a cache (ADR 0008) |
| Dedicated vector DB (Qdrant) / Postgres + pgvector | Real ANN index | Extra service, or replaces MySQL against the owner's constraint |

## Decision
- Keyword: `FULLTEXT(name, other_names, short_info, detail_md)` in natural-language mode, collation
  `utf8mb4_0900_ai_ci`.
- Semantic: `embedding-service` (Python, sentence-transformers `BAAI/bge-m3`, dense 1024-d, normalized)
  embeds `name + other names + short info + first part of detail` at seed time and each query at chat time;
  `chat-service` loads all vectors at startup (and on dataset version change) and ranks by dot product.
- Merge: Reciprocal Rank Fusion (k = 60); top-k from config.

## Consequences
- Gain: no new database; easy to explain and test.
- Lose: the model (~2.2 GB) needs a volume and RAM in the embedding container.
- Revisit when: the dataset exceeds ~100k records or editing makes re-embedding frequent.
