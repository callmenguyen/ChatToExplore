"""Client for embedding-service (EMBED_REQ/EMBED_RES over CTE1, docs/protocol.md)."""
from __future__ import annotations

import uuid

from cte_protocol import Frame, MessageType, ProtocolError, request


class EmbeddingUnavailable(Exception):
    """embedding-service could not produce the vectors we need; the message says why."""


class TcpEmbedder:
    def __init__(self, host: str, port: int, *, timeout: float, max_payload: int, batch_size: int, model: str, dim: int):
        self.host = host
        self.port = port
        self.timeout = timeout
        self.max_payload = max_payload
        self.batch_size = batch_size
        self.model = model
        self.dim = dim

    def _where(self) -> str:
        return f"embedding-service at {self.host}:{self.port}"

    def embed(self, texts: list[str]) -> list[bytes]:
        vectors: list[bytes] = []
        for start in range(0, len(texts), self.batch_size):
            vectors.extend(self._embed_batch(texts[start : start + self.batch_size]))
            print(f"Embedded {len(vectors)}/{len(texts)} texts", flush=True)
        return vectors

    def _embed_batch(self, texts: list[str]) -> list[bytes]:
        req = Frame(MessageType.EMBED_REQ, uuid.uuid4(), {"texts": texts})
        try:
            res = request(self.host, self.port, req, self.max_payload, timeout=self.timeout)
        except ProtocolError as exc:
            raise EmbeddingUnavailable(f"{self._where()} unavailable ({exc.code}: {exc})") from exc
        if res.type == MessageType.ERROR:
            raise EmbeddingUnavailable(f"{self._where()} unavailable ({res.payload.get('code')}: {res.payload.get('message')})")
        if res.type != MessageType.EMBED_RES:
            raise EmbeddingUnavailable(f"{self._where()} answered {res.type.name} instead of EMBED_RES")
        p = res.payload
        if p.get("model") != self.model:
            raise EmbeddingUnavailable(f"{self._where()} serves model {p.get('model')!r}, expected {self.model!r}")
        if p.get("dim") != self.dim:
            raise EmbeddingUnavailable(f"{self._where()} returns dim {p.get('dim')}, expected {self.dim}")
        vectors = p.get("vectors")
        if not isinstance(vectors, list) or len(vectors) != len(texts):
            raise EmbeddingUnavailable(f"{self._where()} returned {len(vectors or [])} vectors for {len(texts)} texts")
        for v in vectors:
            if not isinstance(v, bytes) or len(v) != 4 * self.dim:
                raise EmbeddingUnavailable(f"{self._where()} returned a vector that is not {self.dim} float32 values (dim)")
        return vectors
