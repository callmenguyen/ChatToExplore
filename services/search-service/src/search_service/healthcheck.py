"""Healthcheck CLI for search-service (CTE1 PING → PONG on 127.0.0.1)."""

from __future__ import annotations

import sys
import uuid

from cte_config import Config, or_exit
from cte_protocol import Frame, MessageType, ProtocolError, request

from .service import load_settings


def main() -> None:
    settings = or_exit(lambda: load_settings(Config.from_environment()))
    try:
        reply = request("127.0.0.1", settings.port, Frame(MessageType.PING, uuid.uuid4(), {}), settings.max_payload,
                        timeout=5.0)
    except (ProtocolError, OSError) as exc:
        print(f"Healthcheck failed: {exc}", file=sys.stderr)
        sys.exit(1)
    sys.exit(0 if reply.type == MessageType.PONG else 1)
