# embedding-service

Serves L2-normalized sentence embeddings (e.g. `BAAI/bge-m3`) over the CTE1 binary TCP protocol (`docs/protocol.md`).

On startup it loads configuration via `cte_config`, loads the configured `SentenceTransformer` model, verifies that the model's embedding dimension matches `embedding.dim`, and only then begins accepting `PING` and `EMBED_REQ` frames.

## Configuration keys

All keys are required (no built-in defaults) and can be overridden with environment variables:

| Key | Env override | Type | Meaning |
|---|---|---|---|
| `protocol.maxPayloadBytes` | `PROTOCOL_MAX_PAYLOAD_BYTES` | int | Maximum CTE1 frame payload size in bytes |
| `embedding.host` | `EMBEDDING_HOST` | string | TCP bind address |
| `embedding.port` | `EMBEDDING_PORT` | int | TCP listen port |
| `embedding.model` | `EMBEDDING_MODEL` | string | Hugging Face / SentenceTransformer model ID |
| `embedding.dim` | `EMBEDDING_DIM` | int | Expected embedding vector dimension |
| `embedding.batchSize` | `EMBEDDING_BATCH_SIZE` | int | Batch size passed to `model.encode` |
| `embedding.maxTexts` | `EMBEDDING_MAX_TEXTS` | int | Maximum number of texts per `EMBED_REQ` |
| `embedding.device` | `EMBEDDING_DEVICE` | string | PyTorch device (e.g. `cpu`, `cuda`, `mps`) |

## Running locally

Set `CONFIG_FILE` to the absolute path of `config.json`, then start the service:

```sh
CONFIG_FILE=/path/to/config.json uv run --frozen --package embedding-service embedding-service
```

Check health (sends a CTE1 `PING` to `127.0.0.1:<embedding.port>` with a 5 s timeout):

```sh
CONFIG_FILE=/path/to/config.json uv run --frozen --package embedding-service embedding-healthcheck
```

## Running tests

```sh
cd services/embedding-service && uv run --frozen pytest -q
```

To skip the real-model download test (`@pytest.mark.model`):

```sh
cd services/embedding-service && uv run --frozen pytest -q -m "not model"
```
