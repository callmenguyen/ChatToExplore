"""Settings and the CTE1 handler for search-service."""

from __future__ import annotations

import logging
from collections.abc import Callable
from dataclasses import dataclass
from typing import Any

from cte_config import Config, ConfigError
from cte_protocol import Frame, MessageType

from .gemini import SearchFailed
from .registry import SecretUnavailable

_LOG = logging.getLogger("search_service")
API_KEY = "GEMINI_API_KEY"


@dataclass(frozen=True, slots=True)
class Settings:
    host: str
    port: int
    model: str
    timeout_seconds: float
    max_query_chars: int
    max_payload: int
    registry_host: str
    registry_port: int
    registry_timeout: float


def _positive(value: int, key: str) -> int:
    if value <= 0:
        raise ConfigError(f"Invalid config: {key} (expected positive int, set it in config.json)", key=key)
    return value


def load_settings(config: Config) -> Settings:
    return Settings(
        host=config.str("search.host"),
        port=_positive(config.int("search.port"), "search.port"),
        model=config.str("search.model"),
        timeout_seconds=config.float("search.timeoutSeconds"),
        max_query_chars=_positive(config.int("search.maxQueryChars"), "search.maxQueryChars"),
        max_payload=_positive(config.int("protocol.maxPayloadBytes"), "protocol.maxPayloadBytes"),
        registry_host=config.str("secretRegistry.host"),
        registry_port=_positive(config.int("secretRegistry.port"), "secretRegistry.port"),
        registry_timeout=config.float("secretRegistry.timeoutSeconds"),
    )


def _error(request_id: Any, code: str, message: str) -> Frame:
    return Frame(MessageType.ERROR, request_id, {"code": code, "message": message})


class SearchHandler:
    def __init__(self, registry: Any, searcher: Any, *, max_query_chars: int) -> None:
        self._registry, self._searcher, self._max = registry, searcher, max_query_chars

    def __call__(self, frame: Frame, send: Callable[[Frame], None]) -> None:
        if frame.type != MessageType.SEARCH_REQ:
            send(_error(frame.request_id, "bad_request", f"unsupported message type: {frame.type.name}"))
            return
        query = frame.payload.get("query")
        if not isinstance(query, str) or not query.strip():
            send(_error(frame.request_id, "bad_request", "missing required field: query (non-blank string)"))
            return
        if len(query) > self._max:
            send(_error(frame.request_id, "bad_request", f"query longer than {self._max} characters"))
            return
        try:
            api_key = self._registry.get(API_KEY)
        except SecretUnavailable as exc:
            _LOG.error("%s", exc)
            send(_error(frame.request_id, "unavailable", str(exc)))
            return
        if api_key is None:
            msg = f"{API_KEY} is not set in secret-registry-service (set it: scripts/registry.sh set {API_KEY})"
            _LOG.error("%s", msg)
            send(_error(frame.request_id, "unavailable", msg))
            return
        try:
            text, sources = self._searcher.search(api_key, query.strip())
        except SearchFailed as exc:
            _LOG.warning("%s (request %s)", exc, frame.request_id)
            send(_error(frame.request_id, "unavailable", str(exc)))
            return
        send(Frame(MessageType.SEARCH_RES, frame.request_id, {"text": text, "sources": sources}))
