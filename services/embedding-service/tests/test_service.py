"""Unit tests for embedding-service logging, validation, and healthcheck."""

from __future__ import annotations

import json
import logging
import uuid

import numpy as np
import pytest

from cte_config import Config, ConfigError
from cte_protocol import Frame, MessageType, serve
from embedding_service import healthcheck
from embedding_service.service import EmbeddingHandler, load_settings

RID = uuid.UUID("01234567-89ab-cdef-0123-456789abcdef")

BASE_CONF = {
    "protocol": {"maxPayloadBytes": 65536},
    "embedding": {
        "host": "127.0.0.1",
        "port": 7300,
        "model": "BAAI/bge-m3",
        "dim": 4,
        "batchSize": 8,
        "maxTexts": 4,
        "device": "cpu",
    },
}


def test_encoder_failure_logs_exception_without_input_texts(caplog):
    class FailingEncoder:
        def encode(self, texts, *, batch_size, normalize_embeddings, convert_to_numpy):
            raise RuntimeError("cuda out of memory")

    h = EmbeddingHandler(FailingEncoder(), model_name="BAAI/bge-m3", dim=4, batch_size=8, max_texts=4)
    sent = []
    secret_text = "SENSITIVE_INPUT_TEXT_DO_NOT_LOG"
    with caplog.at_level(logging.INFO, logger="embedding_service.service"):
        h(Frame(MessageType.EMBED_REQ, RID, {"texts": [secret_text]}), sent.append)

    assert len(sent) == 1
    assert sent[0].type == MessageType.ERROR
    assert sent[0].payload["code"] == "unavailable"
    assert sent[0].request_id == RID
    assert any(r.levelno >= logging.ERROR and r.exc_info is not None for r in caplog.records)
    for record in caplog.records:
        if record.levelno >= logging.INFO:
            assert secret_text not in record.getMessage()


def test_encoder_wrong_shape_returns_unavailable():
    class BadShapeEncoder:
        def encode(self, texts, *, batch_size, normalize_embeddings, convert_to_numpy):
            return np.zeros((0, 4), dtype=np.float32)

    h = EmbeddingHandler(BadShapeEncoder(), model_name="BAAI/bge-m3", dim=4, batch_size=8, max_texts=4)
    sent = []
    h(Frame(MessageType.EMBED_REQ, RID, {"texts": ["hello"]}), sent.append)
    assert len(sent) == 1
    assert sent[0].type == MessageType.ERROR
    assert sent[0].payload["code"] == "unavailable"


@pytest.mark.parametrize(
    ("section", "key", "value"),
    [
        ("embedding", "port", 0),
        ("embedding", "dim", 0),
        ("embedding", "batchSize", -1),
        ("embedding", "maxTexts", 0),
        ("protocol", "maxPayloadBytes", 0),
    ],
)
def test_load_settings_rejects_non_positive_ints(tmp_path, section, key, value):
    conf = json.loads(json.dumps(BASE_CONF))
    conf[section][key] = value
    p = tmp_path / "config.json"
    p.write_text(json.dumps(conf), encoding="utf-8")
    with pytest.raises(ConfigError):
        load_settings(Config.load(p, env={}))


def _write_config(tmp_path, port: int) -> str:
    conf = json.loads(json.dumps(BASE_CONF))
    conf["embedding"]["port"] = port
    p = tmp_path / "config.json"
    p.write_text(json.dumps(conf), encoding="utf-8")
    return str(p)


def test_healthcheck_exits_0_on_pong(tmp_path, monkeypatch):
    srv = serve("127.0.0.1", 0, 65536, lambda _f, _s: None)
    try:
        cfg_path = _write_config(tmp_path, srv.port)
        monkeypatch.setenv("CONFIG_FILE", cfg_path)
        with pytest.raises(SystemExit) as exc:
            healthcheck.main()
        assert exc.value.code == 0
    finally:
        srv.close()


def test_healthcheck_exits_1_when_unreachable(tmp_path, monkeypatch, capsys):
    srv = serve("127.0.0.1", 0, 65536, lambda _f, _s: None)
    dead_port = srv.port
    srv.close()

    cfg_path = _write_config(tmp_path, dead_port)
    monkeypatch.setenv("CONFIG_FILE", cfg_path)
    with pytest.raises(SystemExit) as exc:
        healthcheck.main()
    assert exc.value.code == 1
    err = capsys.readouterr().err.strip()
    assert err.startswith("Healthcheck failed:")
    assert "\n" not in err


def test_healthcheck_exits_1_on_non_pong_reply(tmp_path, monkeypatch, capsys):
    cfg_path = _write_config(tmp_path, 7300)
    monkeypatch.setenv("CONFIG_FILE", cfg_path)
    monkeypatch.setattr(
        healthcheck,
        "request",
        lambda *_args, **_kwargs: Frame(MessageType.ERROR, RID, {"code": "busy", "message": "busy"}),
    )
    with pytest.raises(SystemExit) as exc:
        healthcheck.main()
    assert exc.value.code == 1
    err = capsys.readouterr().err.strip()
    assert err == "Healthcheck failed: expected PONG, got ERROR"
