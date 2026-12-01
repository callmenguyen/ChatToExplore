"""CLI tool `cte-dump` to decode a CTE1 byte stream into JSON lines."""

from __future__ import annotations

import json
import sys
from typing import Any, BinaryIO

from .codec import ProtocolError, read_frame

_DUMP_MAX_PAYLOAD = 64 * 1024 * 1024


def _to_jsonable(obj: Any) -> Any:
    if isinstance(obj, bytes):
        return {"$bin": obj.hex()}
    if isinstance(obj, dict):
        return {k: _to_jsonable(v) for k, v in obj.items()}
    if isinstance(obj, list):
        return [_to_jsonable(x) for x in obj]
    return obj


def _dump_stream(stream: BinaryIO) -> int:
    while True:
        try:
            frame = read_frame(stream, _DUMP_MAX_PAYLOAD)
        except ProtocolError as exc:
            print(f"error ({exc.code}): {exc}", file=sys.stderr)
            return 1
        if frame is None:
            return 0
        line = {
            "type": frame.type.name,
            "requestId": str(frame.request_id),
            "payload": _to_jsonable(frame.payload),
        }
        print(json.dumps(line, ensure_ascii=False))


def main() -> None:
    if len(sys.argv) != 2:
        print("usage: cte-dump <file|->", file=sys.stderr)
        sys.exit(2)

    target = sys.argv[1]
    if target == "-":
        rc = _dump_stream(sys.stdin.buffer)
    else:
        with open(target, "rb") as f:
            rc = _dump_stream(f)
    sys.exit(rc)
