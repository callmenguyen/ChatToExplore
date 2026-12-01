"""Client for secret-registry-service (ADR 0018): REGISTRY_GET → value or None."""

from __future__ import annotations

import uuid

from cte_protocol import Frame, MessageType, ProtocolError, request


class SecretUnavailable(Exception):
    """The registry could not give the value (unreachable, refused, or another error). Never carries a value."""


class RegistryClient:
    def __init__(self, host: str, port: int, *, timeout: float, max_payload: int) -> None:
        self._host, self._port, self._timeout, self._max_payload = host, port, timeout, max_payload

    def get(self, key: str) -> str | None:
        """Return the current value, or None when the key was never set."""
        try:
            reply = request(self._host, self._port, Frame(MessageType.REGISTRY_GET, uuid.uuid4(), {"key": key}),
                            self._max_payload, self._timeout)
        except ProtocolError as exc:
            raise SecretUnavailable(f"secret-registry-service unreachable at {self._host}:{self._port} ({exc.code})") from exc
        if reply.type == MessageType.ERROR:
            code = reply.payload.get("code")
            if code == "forbidden":
                raise SecretUnavailable(f"secret-registry-service refused {key} for this service "
                                        f"(add it to readers in config.json secretRegistry.keys.{key})")
            raise SecretUnavailable(f"secret-registry-service: {code}: {reply.payload.get('message')}")
        if reply.type != MessageType.REGISTRY_VALUE or reply.payload.get("key") != key:
            raise SecretUnavailable(f"secret-registry-service: unexpected reply {reply.type.name} for {key}")
        value = reply.payload.get("value")
        return value if isinstance(value, str) else None
