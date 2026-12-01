"""CTE1 binary framing and canonical MessagePack codec."""

from __future__ import annotations

import io
import struct
import uuid
from dataclasses import dataclass
from enum import IntEnum
from typing import Any, BinaryIO

import msgpack

_MAGIC = b"CTE1"
_VERSION = 1
_HEADER_SIZE = 27
_ZERO_UUID = uuid.UUID(int=0)


class MessageType(IntEnum):
    PING = 0x01
    PONG = 0x02
    ERROR = 0x0F
    CHAT_SUBMIT = 0x10
    CHAT_EVENT = 0x11
    CHAT_DONE = 0x12
    SEARCH_REQ = 0x20
    SEARCH_RES = 0x21
    EMBED_REQ = 0x30
    EMBED_RES = 0x31
    REGISTRY_GET = 0x40
    REGISTRY_VALUE = 0x41


@dataclass(frozen=True)
class Frame:
    type: MessageType
    request_id: uuid.UUID
    payload: dict[str, Any]


class ProtocolError(Exception):
    def __init__(
        self,
        code: str,
        message: str = "",
        request_id: uuid.UUID | None = None,
    ) -> None:
        super().__init__(message or code)
        self.code = code
        self.request_id = request_id


def _canonicalize(obj: Any) -> Any:
    if isinstance(obj, dict):
        out: dict[str, Any] = {}
        for k in sorted(obj.keys(), key=_utf8_key):
            out[k] = _canonicalize(obj[k])
        return out
    if isinstance(obj, list):
        return [_canonicalize(x) for x in obj]
    if isinstance(obj, (bytearray, memoryview)):
        return bytes(obj)
    return obj


def _utf8_key(key: Any) -> bytes:
    if not isinstance(key, str):
        raise ProtocolError("bad_payload", f"map key must be str, got {type(key).__name__}")
    return key.encode("utf-8")


def _validate_decoded(obj: Any) -> None:
    if isinstance(obj, dict):
        for k, v in obj.items():
            if not isinstance(k, str):
                raise ProtocolError("bad_payload", f"map key must be str, got {type(k).__name__}")
            _validate_decoded(v)
    elif isinstance(obj, list):
        for item in obj:
            _validate_decoded(item)


def encode(frame: Frame, max_payload: int) -> bytes:
    """Encode a Frame into canonical CTE1 wire bytes."""
    if not isinstance(frame.payload, dict):
        raise ProtocolError("bad_payload", "payload must be a dict")
    try:
        msg_type = MessageType(frame.type)
    except ValueError as exc:
        raise ProtocolError("unknown_type", f"unknown message type: {frame.type}") from exc

    canonical = _canonicalize(frame.payload)
    try:
        body = msgpack.packb(canonical, use_bin_type=True)
    except (TypeError, ValueError, msgpack.PackException) as exc:
        raise ProtocolError("bad_payload", f"cannot pack payload: {exc}") from exc

    if len(body) > max_payload:
        raise ProtocolError("too_large", f"payload length {len(body)} exceeds {max_payload}")

    header = (
        _MAGIC
        + bytes((_VERSION, int(msg_type), 0))
        + frame.request_id.bytes
        + struct.pack(">I", len(body))
    )
    return header + body


def _read_exact(stream: BinaryIO, n: int, *, allow_clean_eof: bool = False) -> bytes | None:
    chunks: list[bytes] = []
    remaining = n
    while remaining > 0:
        chunk = stream.read(remaining)
        if not chunk:
            if allow_clean_eof and not chunks:
                return None
            raise ProtocolError("truncated", "unexpected EOF while reading frame")
        chunks.append(chunk)
        remaining -= len(chunk)
    return b"".join(chunks)


def read_frame(stream: BinaryIO, max_payload: int) -> Frame | None:
    """Read and validate one CTE1 Frame from a binary stream, or None on clean EOF."""
    header = _read_exact(stream, _HEADER_SIZE, allow_clean_eof=True)
    if header is None:
        return None

    if header[0:4] != _MAGIC:
        raise ProtocolError("bad_magic", "invalid magic bytes", _ZERO_UUID)
    if header[4] != _VERSION:
        raise ProtocolError("bad_version", f"unsupported version {header[4]}", _ZERO_UUID)

    type_code = header[5]
    flags = header[6]
    if flags != 0:
        raise ProtocolError("bad_flags", f"non-zero flags {flags}", _ZERO_UUID)

    request_id = uuid.UUID(bytes=header[7:23])
    length = struct.unpack(">I", header[23:27])[0]

    try:
        msg_type = MessageType(type_code)
    except ValueError as exc:
        raise ProtocolError("unknown_type", f"unknown message type {type_code}", request_id) from exc

    if length > max_payload:
        raise ProtocolError("too_large", f"payload length {length} exceeds {max_payload}", request_id)
    if length == 0:
        raise ProtocolError("bad_payload", "empty payload", request_id)

    body = _read_exact(stream, length)
    assert body is not None

    try:
        unpacker = msgpack.Unpacker(io.BytesIO(body), raw=False, strict_map_key=True)
        payload = unpacker.unpack()
        if unpacker.tell() != len(body):
            raise ProtocolError("bad_payload", "trailing bytes in payload", request_id)
    except ProtocolError:
        raise
    except (msgpack.UnpackException, ValueError, UnicodeDecodeError) as exc:
        raise ProtocolError("bad_payload", f"invalid MessagePack payload: {exc}", request_id) from exc

    if not isinstance(payload, dict):
        raise ProtocolError("bad_payload", "payload must be a map", request_id)
    try:
        _validate_decoded(payload)
    except ProtocolError as exc:
        raise ProtocolError(exc.code, str(exc), request_id) from exc

    return Frame(msg_type, request_id, payload)
