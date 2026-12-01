"""CLI entrypoint for search-service."""

from __future__ import annotations

import logging
import signal
import sys
import threading

from cte_config import Config, or_exit
from cte_protocol import serve

from .gemini import GeminiSearcher
from .registry import RegistryClient
from .service import SearchHandler, load_settings

_LOG = logging.getLogger("search_service")


def main() -> None:
    settings = or_exit(lambda: load_settings(Config.from_environment()))
    logging.basicConfig(level=logging.INFO, format="search-service %(levelname)s %(message)s", stream=sys.stderr)
    registry = RegistryClient(settings.registry_host, settings.registry_port,
                              timeout=settings.registry_timeout, max_payload=settings.max_payload)
    searcher = GeminiSearcher(model=settings.model, timeout_seconds=settings.timeout_seconds)
    server = serve(settings.host, settings.port, settings.max_payload,
                   SearchHandler(registry, searcher, max_query_chars=settings.max_query_chars))
    _LOG.info("Listening on %s:%d (model %s; GEMINI_API_KEY read from secret-registry-service per request)",
              settings.host, server.port, settings.model)

    stop = threading.Event()
    signal.signal(signal.SIGTERM, lambda *_: stop.set())
    signal.signal(signal.SIGINT, lambda *_: stop.set())
    try:
        stop.wait()
    finally:
        _LOG.info("Shutting down")
        server.close()
