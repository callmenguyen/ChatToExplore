"""Regenerates vectors.json: uv run --no-project --with msgpack python libs/protocol-test-vectors/generate.py libs/protocol-test-vectors/vectors.json"""
import json, struct, uuid, msgpack, sys
MAX = 1024
def canon(o):
    if isinstance(o, dict): return {k: canon(o[k]) for k in sorted(o)}
    if isinstance(o, list): return [canon(x) for x in o]
    return o
def tojson(o):
    if isinstance(o, bytes): return {"$bin": o.hex()}
    if isinstance(o, dict): return {k: tojson(v) for k, v in o.items()}
    if isinstance(o, list): return [tojson(x) for x in o]
    return o
def frame(t, rid, payload, magic=b"CTE1", ver=1, flags=0, raw=None, length=None):
    body = raw if raw is not None else msgpack.packb(canon(payload), use_bin_type=True)
    n = len(body) if length is None else length
    return magic + bytes([ver, t, flags]) + uuid.UUID(rid).bytes + struct.pack(">I", n) + body
Z = "00000000-0000-0000-0000-000000000000"
R = "01234567-89ab-cdef-0123-456789abcdef"
vec = lambda *xs: struct.pack("<%df" % len(xs), *xs)
valid = [
 ("ping_empty", 0x01, Z, {}),
 ("pong_with_id", 0x02, R, {}),
 ("error_utf8", 0x0F, R, {"message": "Hệ thống đang bận, vui lòng thử lại", "code": "busy"}),
 ("chat_submit_history", 0x10, R, {"username": "an_nguyen", "text": "Trần Hưng Đạo là ai?",
     "history": [{"role": "user", "content": "Xin chào"}, {"role": "assistant", "content": "Chào bạn!"}]}),
 ("chat_event_status", 0x11, R, {"event": "status", "text": "Đang tìm trong dữ liệu…"}),
 ("chat_event_scroll_bce", 0x11, R, {"event": "action", "type": "scroll_to", "figureId": 42, "anchorYear": -2524}),
 ("chat_event_scroll_nil_year", 0x11, R, {"event": "action", "type": "scroll_to", "figureId": 300, "anchorYear": None}),
 ("chat_done_sources", 0x12, R, {"markdown": "**Trần Hưng Đạo** (1228–1300)", "sources": [{"url": "https://vi.wikipedia.org/wiki/Tr%E1%BA%A7n_H%C6%B0ng_%C4%90%E1%BA%A1o", "title": "Wikipedia"}]}),
 ("search_req_long_string", 0x20, R, {"query": "vị tướng ba lần đánh thắng quân Nguyên Mông thời nhà Trần"}),
 ("search_res_empty_sources", 0x21, R, {"text": "Không có kết quả.", "sources": []}),
 ("embed_req_two_texts", 0x30, R, {"texts": ["Lê Lợi", "Nguyễn Trãi"]}),
 ("embed_res_bin_vectors", 0x31, R, {"dim": 2, "model": "BAAI/bge-m3", "vectors": [vec(0.6, 0.8), vec(1.0, 0.0)]}),
 ("registry_get", 0x40, R, {"key": "LLM_BASE_URL"}),
 ("registry_value_set", 0x41, R, {"key": "LLM_BASE_URL", "value": "https://llm.example.org/v1", "updatedAt": "2026-12-02T10:00:00Z"}),
 ("registry_value_nil", 0x41, R, {"key": "GEMINI_API_KEY", "value": None, "updatedAt": None}),
 ("int_widths", 0x11, R, {"event": "status", "text": "x", "a": 127, "b": 128, "c": 65536, "d": -33, "e": -40000, "f": 4294967296, "g": True, "h": False}),
]
out = {"maxPayload": MAX, "valid": [], "invalid": []}
for name, t, rid, payload in valid:
    out["valid"].append({"name": name, "type": t, "requestId": rid, "payload": tojson(payload), "hex": frame(t, rid, payload).hex()})
good = msgpack.packb({}, use_bin_type=True)
inv = [
 ("bad_magic", frame(1, Z, {}, magic=b"CTE2"), "bad_magic"),
 ("bad_version", frame(1, Z, {}, ver=2), "bad_version"),
 ("bad_flags", frame(1, Z, {}, flags=1), "bad_flags"),
 ("unknown_type", frame(0x7F, R, {}), "unknown_type"),
 ("too_large", frame(0x20, R, None, raw=b"", length=MAX + 1), "too_large"),
 ("zero_length", frame(0x01, R, None, raw=b""), "bad_payload"),
 ("payload_is_array", frame(0x20, R, None, raw=msgpack.packb(["x"])), "bad_payload"),
 ("payload_int_key", frame(0x20, R, None, raw=msgpack.packb({1: "x"})), "bad_payload"),
 ("payload_trailing_bytes", frame(0x20, R, None, raw=good + b"\xc0"), "bad_payload"),
 ("payload_not_msgpack", frame(0x20, R, None, raw=b"\xc1"), "bad_payload"),
 ("truncated_header", frame(0x01, R, {})[:10], "truncated"),
 ("truncated_payload", frame(0x20, R, {"query": "abc"})[:-2], "truncated"),
]
for name, b, code in inv:
    out["invalid"].append({"name": name, "hex": b.hex(), "error": code})
json.dump(out, open(sys.argv[1], "w"), ensure_ascii=False, indent=2); open(sys.argv[1], "a").write("\n")
print(len(out["valid"]), len(out["invalid"]))
