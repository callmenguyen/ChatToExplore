"""Acceptance tests for the Python CTE1 codec, server and client (docs/protocol.md, Platform PF-12)."""
import io
import json
import socket
import uuid
from pathlib import Path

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

VECTORS = json.loads((Path(__file__).resolve().parents[2] / "protocol-test-vectors" / "vectors.json").read_text(encoding="utf-8"))
MAX = VECTORS["maxPayload"]


def from_json(o):
    if isinstance(o, dict):
        if set(o) == {"$bin"}:
            return bytes.fromhex(o["$bin"])
        return {k: from_json(v) for k, v in o.items()}
    if isinstance(o, list):
        return [from_json(x) for x in o]
    return o


@pytest.mark.parametrize("v", VECTORS["valid"], ids=lambda v: v["name"])
def test_encode_matches_vector(v):
    frame = Frame(MessageType(v["type"]), uuid.UUID(v["requestId"]), from_json(v["payload"]))
    assert encode(frame, MAX).hex() == v["hex"]


@pytest.mark.parametrize("v", VECTORS["valid"], ids=lambda v: v["name"])
def test_decode_matches_vector(v):
    frame = read_frame(io.BytesIO(bytes.fromhex(v["hex"])), MAX)
    assert frame == Frame(MessageType(v["type"]), uuid.UUID(v["requestId"]), from_json(v["payload"]))


@pytest.mark.parametrize("v", VECTORS["invalid"], ids=lambda v: v["name"])
def test_invalid_vector_raises_code(v):
    with pytest.raises(ProtocolError) as e:
        read_frame(io.BytesIO(bytes.fromhex(v["hex"])), MAX)
    assert e.value.code == v["error"]


def test_clean_eof_returns_none():
    assert read_frame(io.BytesIO(b""), MAX) is None


def test_two_frames_back_to_back():
    a, b = VECTORS["valid"][0]["hex"], VECTORS["valid"][3]["hex"]
    s = io.BytesIO(bytes.fromhex(a + b))
    assert read_frame(s, MAX).type == MessageType(VECTORS["valid"][0]["type"])
    assert read_frame(s, MAX).type == MessageType(VECTORS["valid"][3]["type"])
    assert read_frame(s, MAX) is None


def test_encode_rejects_oversize_payload():
    with pytest.raises(ProtocolError) as e:
        encode(Frame(MessageType.SEARCH_REQ, uuid.uuid4(), {"query": "x" * (MAX + 10)}), MAX)
    assert e.value.code == "too_large"


# ---- server / client (PF-12) ----

RID = uuid.UUID("01234567-89ab-cdef-0123-456789abcdef")


def echo_handler(frame, send):
    if frame.type == MessageType.SEARCH_REQ:
        if frame.payload.get("query") == "boom":
            raise RuntimeError("handler failed")
        send(Frame(MessageType.SEARCH_RES, frame.request_id, {"text": frame.payload["query"].upper(), "sources": []}))
    elif frame.type == MessageType.CHAT_SUBMIT:
        send(Frame(MessageType.CHAT_EVENT, frame.request_id, {"event": "status", "text": "1"}))
        send(Frame(MessageType.CHAT_EVENT, frame.request_id, {"event": "status", "text": "2"}))
        send(Frame(MessageType.CHAT_DONE, frame.request_id, {"markdown": "done", "sources": []}))


@pytest.fixture
def server():
    srv = serve("127.0.0.1", 0, MAX, echo_handler)
    yield srv
    srv.close()


def raw_exchange(port, data):
    with socket.create_connection(("127.0.0.1", port), timeout=5) as s:
        s.sendall(data)
        f = s.makefile("rb")
        reply = read_frame(f, MAX)
        rest = f.read()
    return reply, rest


@pytest.mark.parametrize("name, code", [("bad_magic", "bad_magic"), ("bad_version", "bad_version"), ("unknown_type", "unknown_type"), ("too_large", "too_large"), ("payload_is_array", "bad_payload")])
def test_pf12_bad_frame_gets_error_then_close_and_server_survives(server, name, code):
    hexdata = next(v["hex"] for v in VECTORS["invalid"] if v["name"] == name)
    reply, rest = raw_exchange(server.port, bytes.fromhex(hexdata))
    assert reply.type == MessageType.ERROR and reply.payload["code"] == code
    assert rest == b""  # server closed the connection
    pong = request("127.0.0.1", server.port, Frame(MessageType.PING, RID, {}), MAX, timeout=5)
    assert pong == Frame(MessageType.PONG, RID, {})


def test_request_response(server):
    res = request("127.0.0.1", server.port, Frame(MessageType.SEARCH_REQ, RID, {"query": "lê lợi"}), MAX, timeout=5)
    assert res == Frame(MessageType.SEARCH_RES, RID, {"text": "LÊ LỢI", "sources": []})


def test_handler_exception_becomes_internal_error(server):
    res = request("127.0.0.1", server.port, Frame(MessageType.SEARCH_REQ, RID, {"query": "boom"}), MAX, timeout=5)
    assert res.type == MessageType.ERROR and res.payload["code"] == "internal" and res.request_id == RID
    assert request("127.0.0.1", server.port, Frame(MessageType.PING, RID, {}), MAX, timeout=5).type == MessageType.PONG


def test_stream_yields_events_until_done(server):
    frames = list(stream("127.0.0.1", server.port, Frame(MessageType.CHAT_SUBMIT, RID, {"username": "a", "text": "hi", "history": []}), MAX, timeout=5))
    assert [f.type for f in frames] == [MessageType.CHAT_EVENT, MessageType.CHAT_EVENT, MessageType.CHAT_DONE]
    assert all(f.request_id == RID for f in frames)


def test_client_timeout_raises_timeout():
    silent = socket.socket()
    silent.bind(("127.0.0.1", 0))
    silent.listen(1)
    try:
        with pytest.raises(ProtocolError) as e:
            request("127.0.0.1", silent.getsockname()[1], Frame(MessageType.PING, RID, {}), MAX, timeout=0.5)
        assert e.value.code == "timeout"
    finally:
        silent.close()


def test_connection_refused_raises_unavailable():
    s = socket.socket()
    s.bind(("127.0.0.1", 0))
    port = s.getsockname()[1]
    s.close()
    with pytest.raises(ProtocolError) as e:
        request("127.0.0.1", port, Frame(MessageType.PING, RID, {}), MAX, timeout=1)
    assert e.value.code == "unavailable"
