"""Healthcheck CLI for embedding-service (sends CTE1 PING, expects PONG)."""

from __future__ import annotations

import sys
import uuid

from cte_config import Config, or_exit
from cte_protocol import Frame, MessageType, ProtocolError, request

from .service import load_settings


def main() -> None:
    """Send PING to 127.0.0.1:<port> with a 5 s timeout; exit 0 on PONG, 1 otherwise."""
    settings = or_exit(lambda: load_settings(Config.from_environment()))
    try:
        reply = request(
            "127.0.0.1",
            settings.port,
            Frame(MessageType.PING, uuid.uuid4(), {}),
            settings.max_payload,
            timeout=5.0,
        )
    except (ProtocolError, OSError) as exc:
        reason = str(exc).replace("\r", " ").replace("\n", " ")
        print(f"Healthcheck failed: {reason}", file=sys.stderr)
        sys.exit(1)

    if reply.type != MessageType.PONG:
        print(f"Healthcheck failed: expected PONG, got {reply.type.name}", file=sys.stderr)
        sys.exit(1)

    sys.exit(0)
