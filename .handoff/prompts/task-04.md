You are working on task 04 in .handoff/PLAN.md. Read that file first, then docs/protocol.md (EMBED_REQ/EMBED_RES,
error codes), docs/configuration.md, libs/protocol-py/README.md, libs/config-py/README.md and
services/embedding-service/tests/test_acceptance.py (it defines the exact API).

## Task
Implement embedding-service (GitHub issue #16) in services/embedding-service/src/embedding_service/:

- `service.py`:
  - `Settings` frozen dataclass: host, port, model, dim, batch_size, max_texts, device, max_payload.
  - `load_settings(config) -> Settings` reading `embedding.host`, `embedding.port`, `embedding.model`, `embedding.dim`,
    `embedding.batchSize`, `embedding.maxTexts`, `embedding.device`, `protocol.maxPayloadBytes`.
  - `verify_dimension(*, model, actual, expected)` raising `cte_config.ConfigError` with message
    `Invalid config: embedding.dim (expected <actual> for model <model>, set it in config.json)` when they differ.
  - `EmbeddingHandler(encoder, *, model_name, dim, batch_size, max_texts)`: callable `(frame, send)` for
    `cte_protocol.serve`. EMBED_REQ with `texts`: a non-empty list of non-blank strings, at most max_texts →
    `encoder.encode(texts, batch_size=..., normalize_embeddings=True, convert_to_numpy=True)` → EMBED_RES
    `{dim, model, vectors}` where each vector is `dim` little-endian float32 bytes. Invalid payload or any other frame
    type → ERROR `bad_request` (message says what is wrong). Encoder exception → ERROR `unavailable`, logged with the
    exception but never the input texts at INFO or above. Always reply with the request id.
- `main.py` `main()`: `cte_config.or_exit` around loading `Config.from_environment()` + `load_settings`; configure
  logging (one line per event: service name, level, message); load `SentenceTransformer(model, device=device)`; call
  `verify_dimension` (inside or_exit) with `get_sentence_embedding_dimension()`; only then `serve(...)` and block until
  SIGTERM/SIGINT, then close the server and exit 0.
- `healthcheck.py` `main()`: load settings the same way, send PING to `127.0.0.1:<port>` with a 5 s timeout via
  `cte_protocol.request`; exit 0 on PONG, 1 otherwise (print the reason on one line).
- `services/embedding-service/README.md`: what it does, config keys, how to run locally, how to run tests.
- Add the `embedding.*` keys and `protocol.maxPayloadBytes` to docs/configuration.md's key table (do NOT edit
  config.json — Claude owns it).

## Scope
- You may edit/create: services/embedding-service/src/, services/embedding-service/README.md,
  services/embedding-service/tests/ (new files only), docs/configuration.md (key table rows only).
- Do not touch anything else. Do not run git commit, push, or reset. No new dependencies. No Dockerfile.

## Acceptance
The acceptance spec is .handoff/acceptance/task-04.md. The task is done when every check in it passes. Run those
commands yourself as you go (the `model` test downloads a ~17 MB model from the Hugging Face Hub). The locked files
must not be modified in any way. If you believe a locked test is wrong, stop and explain why in your report instead
of changing it.

## When finished
Write your report to .handoff/reports/task-04.md using the report template in .handoff/PLAN.md.
