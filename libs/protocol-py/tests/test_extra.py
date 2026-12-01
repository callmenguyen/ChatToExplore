"""Additional unit tests for cte_protocol edge cases and cte-dump."""

import io
import json
import socket
import subprocess
import sys
import uuid

import pytest

from cte_protocol import (
    Frame,
    MessageType,
    ProtocolError,
    encode,
    read_frame,
    request,
    serve,
    stream,
)


RID = uuid.UUID("01234567-89ab-cdef-0123-456789abcdef")
MAX = 1024


def test_canonical_key_ordering_utf8_and_nested():
    f1 = Frame(MessageType.CHAT_EVENT, RID, {"b": {"z": 1, "a": 2}, "a": "ok", "đ": True})
    f2 = Frame(MessageType.CHAT_EVENT, RID, {"đ": True, "a": "ok", "b": {"a": 2, "z": 1}})
    assert encode(f1, MAX) == encode(f2, MAX)


def test_encode_rejects_non_str_map_key():
    with pytest.raises(ProtocolError) as exc:
        encode(Frame(MessageType.SEARCH_REQ, RID, {1: "x"}), MAX)  # type: ignore[dict-item]
    assert exc.value.code == "bad_payload"


def test_sequential_requests_on_single_connection():
    def handler(frame, send):
        send(Frame(MessageType.SEARCH_RES, frame.request_id, {"text": frame.payload["query"], "sources": []}))

    srv = serve("127.0.0.1", 0, MAX, handler)
    try:
        with socket.create_connection(("127.0.0.1", srv.port), timeout=5) as s:
            rfile = s.makefile("rb")
            s.sendall(encode(Frame(MessageType.PING, RID, {}), MAX))
            assert read_frame(rfile, MAX) == Frame(MessageType.PONG, RID, {})
            s.sendall(encode(Frame(MessageType.SEARCH_REQ, RID, {"query": "hello"}), MAX))
            res = read_frame(rfile, MAX)
            assert res == Frame(MessageType.SEARCH_RES, RID, {"text": "hello", "sources": []})
    finally:
        srv.close()


def test_stream_stops_at_error_frame():
    def handler(frame, send):
        send(Frame(MessageType.CHAT_EVENT, frame.request_id, {"event": "status", "text": "1"}))
        send(Frame(MessageType.ERROR, frame.request_id, {"code": "busy", "message": "full"}))
        send(Frame(MessageType.CHAT_DONE, frame.request_id, {"markdown": "unreachable", "sources": []}))

    srv = serve("127.0.0.1", 0, MAX, handler)
    try:
        frames = list(stream("127.0.0.1", srv.port, Frame(MessageType.CHAT_SUBMIT, RID, {}), MAX, timeout=5))
        assert [f.type for f in frames] == [MessageType.CHAT_EVENT, MessageType.ERROR]
    finally:
        srv.close()


def test_cte_dump_stdin_and_file(tmp_path):
    f1 = Frame(MessageType.PING, RID, {})
    f2 = Frame(MessageType.EMBED_RES, RID, {"dim": 1, "model": "m", "vectors": [b"\x01\x02"]})
    raw = encode(f1, MAX) + encode(f2, MAX)

    p = tmp_path / "capture.bin"
    p.write_bytes(raw)

    res = subprocess.run(
        [sys.executable, "-c", "from cte_protocol.dump import main; main()", str(p)],
        capture_output=True,
        text=True,
    )
    assert res.returncode == 0
    lines = [json.loads(line) for line in res.stdout.strip().splitlines()]
    assert lines[0] == {"type": "PING", "requestId": str(RID), "payload": {}}
    assert lines[1] == {
        "type": "EMBED_RES",
        "requestId": str(RID),
        "payload": {"dim": 1, "model": "m", "vectors": [{"$bin": "0102"}]},
    }
