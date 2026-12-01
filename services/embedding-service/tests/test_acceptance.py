"""Acceptance tests for embedding-service (ADR 0006, docs/protocol.md EMBED_REQ/EMBED_RES, issue #16)."""
import json
import struct
import uuid

import numpy as np
import pytest

from cte_config import Config, ConfigError
from cte_protocol import Frame, MessageType, request, serve
from embedding_service.service import EmbeddingHandler, Settings, load_settings, verify_dimension

RID = uuid.UUID("01234567-89ab-cdef-0123-456789abcdef")
MAX = 1 << 20


class FakeEncoder:
    """Stands in for SentenceTransformer: returns float32 rows, records the call."""

    def __init__(self, dim=4, fail=False):
        self.dim = dim
        self.fail = fail
        self.calls = []

    def encode(self, texts, *, batch_size, normalize_embeddings, convert_to_numpy):
        self.calls.append({"texts": list(texts), "batch_size": batch_size, "normalize": normalize_embeddings, "numpy": convert_to_numpy})
        if self.fail:
            raise RuntimeError("model crashed")
        rows = [[float(len(t)), 1.0] + [0.0] * (self.dim - 2) for t in texts]
        arr = np.asarray(rows, dtype=np.float32)
        return arr / np.linalg.norm(arr, axis=1, keepdims=True)


def handler(encoder=None, max_texts=3):
    return EmbeddingHandler(encoder or FakeEncoder(), model_name="BAAI/bge-m3", dim=4, batch_size=8, max_texts=max_texts)


def call(h, payload):
    sent = []
    h(Frame(MessageType.EMBED_REQ, RID, payload), sent.append)
    assert len(sent) == 1
    return sent[0]


def floats(blob):
    return list(struct.unpack(f"<{len(blob) // 4}f", blob))


def test_embed_returns_normalized_little_endian_float32_vectors():
    enc = FakeEncoder()
    res = call(handler(enc), {"texts": ["Lê Lợi", "Nguyễn Trãi"]})
    assert res.type == MessageType.EMBED_RES and res.request_id == RID
    assert res.payload["dim"] == 4 and res.payload["model"] == "BAAI/bge-m3"
    vectors = res.payload["vectors"]
    assert len(vectors) == 2 and all(isinstance(v, bytes) and len(v) == 16 for v in vectors)
    for v in vectors:
        assert abs(sum(x * x for x in floats(v)) - 1.0) < 1e-5
    assert floats(vectors[0]) == pytest.approx([6 / 37 ** 0.5, 1 / 37 ** 0.5, 0, 0], rel=1e-6)
    assert enc.calls == [{"texts": ["Lê Lợi", "Nguyễn Trãi"], "batch_size": 8, "normalize": True, "numpy": True}]


@pytest.mark.parametrize(
    "payload",
    [{}, {"texts": []}, {"texts": "Lê Lợi"}, {"texts": ["a", 1]}, {"texts": ["a", "   "]}, {"texts": ["a", "b", "c", "d"]}],
    ids=["missing", "empty", "not-list", "non-str", "blank", "too-many"],
)
def test_bad_requests_get_bad_request_error_and_no_model_call(payload):
    enc = FakeEncoder()
    res = call(handler(enc), payload)
    assert res.type == MessageType.ERROR and res.payload["code"] == "bad_request" and res.request_id == RID
    assert res.payload["message"]
    assert enc.calls == []


def test_model_failure_is_reported_as_unavailable_never_as_empty_vectors():
    res = call(handler(FakeEncoder(fail=True)), {"texts": ["a"]})
    assert res.type == MessageType.ERROR and res.payload["code"] == "unavailable" and res.request_id == RID


def test_other_frame_types_are_bad_requests():
    sent = []
    handler()(Frame(MessageType.SEARCH_REQ, RID, {"query": "x"}), sent.append)
    assert sent[0].type == MessageType.ERROR and sent[0].payload["code"] == "bad_request"


def test_over_tcp_with_ping():
    srv = serve("127.0.0.1", 0, MAX, handler())
    try:
        assert request("127.0.0.1", srv.port, Frame(MessageType.PING, RID, {}), MAX, timeout=5).type == MessageType.PONG
        res = request("127.0.0.1", srv.port, Frame(MessageType.EMBED_REQ, RID, {"texts": ["abc"]}), MAX, timeout=5)
        assert res.type == MessageType.EMBED_RES and len(res.payload["vectors"]) == 1
    finally:
        srv.close()


CONF = {
    "protocol": {"maxPayloadBytes": 4194304},
    "embedding": {"host": "127.0.0.1", "port": 7300, "model": "BAAI/bge-m3", "dim": 1024, "batchSize": 16,
                  "maxTexts": 64, "device": "cpu"},
}


def test_load_settings(tmp_path):
    p = tmp_path / "config.json"
    p.write_text(json.dumps(CONF), encoding="utf-8")
    s = load_settings(Config.load(p, env={"EMBEDDING_PORT": "7400"}))
    assert s == Settings(host="127.0.0.1", port=7400, model="BAAI/bge-m3", dim=1024, batch_size=16, max_texts=64,
                         device="cpu", max_payload=4194304)


def test_load_settings_missing_key_names_it(tmp_path):
    conf = json.loads(json.dumps(CONF))
    del conf["embedding"]["model"]
    p = tmp_path / "config.json"
    p.write_text(json.dumps(conf), encoding="utf-8")
    with pytest.raises(ConfigError, match=r"Missing config: embedding\.model \(set it in config\.json\)"):
        load_settings(Config.load(p, env={}))


def test_verify_dimension():
    verify_dimension(model="BAAI/bge-m3", actual=1024, expected=1024)
    with pytest.raises(ConfigError) as e:
        verify_dimension(model="tiny", actual=128, expected=1024)
    assert str(e.value).startswith("Invalid config: embedding.dim (expected 128 for model tiny")


@pytest.mark.model
def test_real_small_model_end_to_end():
    from sentence_transformers import SentenceTransformer

    model = SentenceTransformer("sentence-transformers-testing/stsb-bert-tiny-safetensors", device="cpu")
    dim = model.get_sentence_embedding_dimension()
    h = EmbeddingHandler(model, model_name="tiny", dim=dim, batch_size=4, max_texts=8)
    res = call(h, {"texts": ["Trần Hưng Đạo", "Lê Lợi", "Nguyễn Trãi"]})
    assert res.type == MessageType.EMBED_RES and res.payload["dim"] == dim
    for v in res.payload["vectors"]:
        assert len(v) == 4 * dim
        assert abs(sum(x * x for x in floats(v)) - 1.0) < 1e-4
