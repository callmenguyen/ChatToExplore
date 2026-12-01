# 0017. Ship precomputed figure embeddings with the dataset

- Status: Accepted (approved by owner, 2026-12-02)
- Date: 2026-12-02 · Decision maker: project owner

## Context
The first `docker compose up` (#22) showed the seeder needs ~35 min to embed 643 figures with bge-m3 on CPU
(~3.4 s per text, 2000 characters each; Docker Desktop on macOS has no GPU). Every new machine or wiped
volume paid that again. Query-time embedding (one short question) is fast and must stay local, because the
owner's LLM server URL changes per Colab run and vectors must come from the same model as the stored ones.

## Decision
- `data/figure-embeddings.json` is committed next to `figures.json`: `{model, dim, maxChars, vectors}` where
  each key is the SHA-256 of the exact text that was embedded and each value is base64 float32 (LE).
- `seed` reuses a vector when its text hash is present and the file's model/dim/maxChars match config
  (mismatch → the seed stops with a message to regenerate); only new or changed texts go to
  embedding-service, in one call.
- `export-embeddings` writes the file from a database seeded from the same `figures.json` (dataset SHA-256
  checked). It is rerun and committed whenever `figures.json` changes.
- embedding-service stays in the stack for chat queries; bge-m3 stays the model (ADR 0006).

## Rejected
- Embedding through the owner's OpenAI-compatible LLM API: RAG would fail whenever Colab is down, the model
  and dimension would change (re-seed, new ADR), and the server's `/v1/embeddings` support is not guaranteed.
- Only lowering `seeder.embedding.maxChars`: still minutes per fresh deploy and less detailed vectors.
- A MySQL dump as the deploy artifact: binary, schema-version-coupled, hides the dataset diff in review.

## Consequences
- Gain: a fresh deploy seeds in seconds after the model download; the dataset diff stays reviewable.
- Lose: ~3.5 MB more in the repo per dataset version; the file must be regenerated with the dataset.
- Revisit when: the model or `maxChars` changes, or the dataset grows past a few thousand figures.
