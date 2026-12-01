"""Core settings, validation, and CTE1 handler for embedding-service."""

from __future__ import annotations

import logging
from collections.abc import Callable
from dataclasses import dataclass
from typing import Any

import numpy as np
from cte_config import Config, ConfigError
from cte_protocol import Frame, MessageType

_LOG = logging.getLogger(__name__)


@dataclass(frozen=True, slots=True)
class Settings:
    """Validated runtime configuration for embedding-service."""

    host: str
    port: int
    model: str
    dim: int
    batch_size: int
    max_texts: int
    device: str
    max_payload: int


def _require_positive(value: int, key: str, *, upper: int | None = None) -> int:
    if value <= 0 or (upper is not None and value > upper):
        bound = f"1..{upper}" if upper is not None else "positive int"
        raise ConfigError(f"Invalid config: {key} (expected {bound}, set it in config.json)", key=key)
    return value


def load_settings(config: Config) -> Settings:
    """Load embedding-service settings from a cte_config.Config instance."""
    return Settings(
        host=config.str("embedding.host"),
        port=_require_positive(config.int("embedding.port"), "embedding.port", upper=65535),
        model=config.str("embedding.model"),
        dim=_require_positive(config.int("embedding.dim"), "embedding.dim"),
        batch_size=_require_positive(config.int("embedding.batchSize"), "embedding.batchSize"),
        max_texts=_require_positive(config.int("embedding.maxTexts"), "embedding.maxTexts"),
        device=config.str("embedding.device"),
        max_payload=_require_positive(config.int("protocol.maxPayloadBytes"), "protocol.maxPayloadBytes"),
    )


def verify_dimension(*, model: str, actual: int | None, expected: int) -> None:
    """Ensure the loaded model's embedding dimension matches config."""
    if actual != expected:
        raise ConfigError(
            f"Invalid config: embedding.dim (expected {actual} for model {model}, set it in config.json)",
            key="embedding.dim",
        )


def _error(request_id: Any, code: str, message: str) -> Frame:
    return Frame(MessageType.ERROR, request_id, {"code": code, "message": message})


class EmbeddingHandler:
    """CTE1 frame handler serving EMBED_REQ using a SentenceTransformer-like encoder."""

    def __init__(self, encoder: Any, *, model_name: str, dim: int, batch_size: int, max_texts: int) -> None:
        self._encoder = encoder
        self._model_name = model_name
        self._dim = dim
        self._batch_size = batch_size
        self._max_texts = max_texts

    def _validate_texts(self, payload: Any) -> tuple[list[str] | None, str | None]:
        if not isinstance(payload, dict) or "texts" not in payload:
            return None, "missing required field: texts"
        texts = payload["texts"]
        if not isinstance(texts, list):
            return None, "texts must be a list of strings"
        if len(texts) == 0:
            return None, "texts must not be empty"
        if len(texts) > self._max_texts:
            return None, f"too many texts: {len(texts)} exceeds maxTexts ({self._max_texts})"
        for item in texts:
            if not isinstance(item, str) or not item.strip():
                return None, "each item in texts must be a non-blank string"
        return texts, None

    def __call__(self, frame: Frame, send: Callable[[Frame], None]) -> None:
        if frame.type != MessageType.EMBED_REQ:
            send(_error(frame.request_id, "bad_request", f"unsupported message type: {frame.type.name}"))
            return

        texts, err = self._validate_texts(frame.payload)
        if err is not None or texts is None:
            send(_error(frame.request_id, "bad_request", err or "invalid request payload"))
            return

        try:
            raw = self._encoder.encode(
                texts,
                batch_size=self._batch_size,
                normalize_embeddings=True,
                convert_to_numpy=True,
            )
            arr = np.asarray(raw, dtype="<f4")
            if arr.ndim != 2 or arr.shape != (len(texts), self._dim):
                raise ValueError(f"unexpected embedding shape {arr.shape}, expected ({len(texts)}, {self._dim})")
        except Exception as exc:
            _LOG.exception("Embedding encoder failed for request %s (count=%d)", frame.request_id, len(texts))
            send(_error(frame.request_id, "unavailable", f"embedding model failed: {exc}"))
            return

        vectors = [np.ascontiguousarray(row, dtype="<f4").tobytes() for row in arr]
        send(
            Frame(
                MessageType.EMBED_RES,
                frame.request_id,
                {"dim": self._dim, "model": self._model_name, "vectors": vectors},
            )
        )
