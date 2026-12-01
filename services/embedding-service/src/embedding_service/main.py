"""CLI entrypoint for embedding-service."""

from __future__ import annotations

import logging
import signal
import sys
import threading

from cte_config import Config, or_exit
from cte_protocol import serve

from .service import EmbeddingHandler, load_settings, verify_dimension

_LOG = logging.getLogger("embedding_service")


def main() -> None:
    """Load config, load and verify the model, then serve CTE1 requests until SIGTERM/SIGINT."""
    settings = or_exit(lambda: load_settings(Config.from_environment()))

    logging.basicConfig(
        level=logging.INFO,
        format="embedding-service %(levelname)s %(message)s",
        stream=sys.stderr,
    )

    from sentence_transformers import SentenceTransformer

    _LOG.info("Loading model %s on device %s", settings.model, settings.device)
    encoder = SentenceTransformer(settings.model, device=settings.device)
    actual_dim = encoder.get_sentence_embedding_dimension()
    or_exit(lambda: verify_dimension(model=settings.model, actual=actual_dim, expected=settings.dim))

    handler = EmbeddingHandler(
        encoder,
        model_name=settings.model,
        dim=settings.dim,
        batch_size=settings.batch_size,
        max_texts=settings.max_texts,
    )
    server = serve(settings.host, settings.port, settings.max_payload, handler)
    _LOG.info("Listening on %s:%d", settings.host, server.port)

    stop_event = threading.Event()

    def _on_signal(_signum: int, _frame: object) -> None:
        stop_event.set()

    signal.signal(signal.SIGTERM, _on_signal)
    signal.signal(signal.SIGINT, _on_signal)

    try:
        stop_event.wait()
    finally:
        _LOG.info("Shutting down")
        server.close()
