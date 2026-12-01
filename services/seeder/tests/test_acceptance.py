"""Acceptance tests for the seeder (DataPipeline §3.3, DP-11…DP-14). Real MySQL 8.4 via Testcontainers (needs Docker)."""
import hashlib
import json
import struct
import uuid
from pathlib import Path

import pymysql
import pytest
from testcontainers.mysql import MySqlContainer

from cte_protocol import Frame, MessageType, serve
from seeder.core import COLUMNS, SeedError, embedding_text, seed
from seeder.embed import EmbeddingUnavailable, TcpEmbedder

MIGRATIONS = Path(__file__).resolve().parents[3] / "db" / "migrations"
DIM = 4
MODEL = "BAAI/bge-m3"


def record(key, kind="figure", **kw):
    base = {c: None for c in COLUMNS}
    base.update(source_key=key, kind=kind, name=f"Nhân vật {key}", year_precision="unknown")
    if kind == "ruler":
        base.update(reign_start=1225, reign_end=1258, reign_text="1225–1258", year_precision="exact", birth_year=1218,
                    death_year=1277, birth_year_estimated=1218)
    base.update(kw)
    return base


def write(path, records):
    path.write_text(json.dumps(records, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return path


class FakeEmbedder:
    def __init__(self, fail=False):
        self.fail = fail
        self.calls = []

    def embed(self, texts):
        self.calls.append(list(texts))
        if self.fail:
            raise EmbeddingUnavailable("embedding-service unavailable at 127.0.0.1:1 (connection refused)")
        return [struct.pack(f"<{DIM}f", float(len(t)), 1.0, 0.0, 0.0) for t in texts]


@pytest.fixture(scope="module")
def mysql():
    with MySqlContainer("mysql:8.4", username="root", password="root-test-pw", dbname="chattoexplore") as c:
        conn = pymysql.connect(host=c.get_container_host_ip(), port=int(c.get_exposed_port(3306)), user="root",
                               password="root-test-pw", database="chattoexplore", autocommit=True)
        with conn.cursor() as cur:
            for f in sorted(MIGRATIONS.glob("V*.sql"), key=lambda p: int(p.name[1:].split("__")[0])):
                sql = (f.read_text(encoding="utf-8").replace("${app_rw_password}", "app-test-pw")
                       .replace("${chat_ro_password}", "ro-test-pw").replace("${flyway:defaultSchema}", "chattoexplore"))
                sql = "\n".join(ln for ln in sql.splitlines() if not ln.strip().startswith("--"))
                for stmt in [s.strip() for s in sql.split(";")]:
                    if stmt:
                        cur.execute(stmt)
        conn.close()
        yield c


@pytest.fixture
def connect(mysql):
    def factory():
        return pymysql.connect(host=mysql.get_container_host_ip(), port=int(mysql.get_exposed_port(3306)), user="app_rw",
                               password="app-test-pw", database="chattoexplore", autocommit=False, charset="utf8mb4")

    conn = factory()
    with conn.cursor() as cur:
        cur.execute("DELETE FROM figures")
        cur.execute("DELETE FROM dataset_meta")
    conn.commit()
    conn.close()
    return factory


def query(connect, sql):
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute(sql)
            return cur.fetchall()
    finally:
        conn.close()


def do_seed(connect, path, embedder):
    return seed(connect, path, embedder, model=MODEL, embed_max_chars=500)


def test_embedding_text_uses_identity_and_content_and_is_capped():
    r = record("danh_nhan:4", name="Trần Hưng Đạo", other_names="Hưng Đạo Vương", title=None, period="IV. Nhà Trần",
               short_info="Đại tướng", detail_md="x" * 1000)
    text = embedding_text(r, 300)
    assert text.startswith("Trần Hưng Đạo") and "Hưng Đạo Vương" in text and "Đại tướng" in text and "IV. Nhà Trần" in text
    assert len(text) <= 300
    assert embedding_text(r, 300) == text  # deterministic


def test_dp11_empty_db_loads_everything(tmp_path, connect):
    path = write(tmp_path / "figures.json", [record("nguyen_thu:1", "ruler", name="Trần Thái Tông"),
                                              record("danh_nhan:1", name="Trần Hưng Đạo", short_info="Đại tướng")])
    emb = FakeEmbedder()
    result = do_seed(connect, path, emb)
    assert (result.status, result.version, result.inserted, result.updated, result.deleted, result.embedded) == ("seeded", 1, 2, 0, 0, 2)
    assert query(connect, "SELECT source_key, name, anchor_year FROM figures ORDER BY source_key") == (
        ("danh_nhan:1", "Trần Hưng Đạo", None), ("nguyen_thu:1", "Trần Thái Tông", 1225))
    assert query(connect, "SELECT COUNT(*), MIN(model), MIN(LENGTH(vector)) FROM figure_embeddings") == ((2, MODEL, 4 * DIM),)
    sha = hashlib.sha256(path.read_bytes()).hexdigest()
    assert query(connect, "SELECT id, version, sha256 FROM dataset_meta") == ((1, 1, sha),)


def test_dp12_same_file_again_writes_nothing(tmp_path, connect):
    path = write(tmp_path / "figures.json", [record("danh_nhan:1")])
    do_seed(connect, path, FakeEmbedder())
    before = query(connect, "SELECT updated_at FROM dataset_meta")
    emb = FakeEmbedder()
    result = do_seed(connect, path, emb)
    assert (result.status, result.version) == ("unchanged", 1)
    assert emb.calls == []
    assert query(connect, "SELECT updated_at FROM dataset_meta") == before


def test_dp13_changed_file_updates_deletes_and_bumps_version(tmp_path, connect):
    path = tmp_path / "figures.json"
    write(path, [record("danh_nhan:1", short_info="A"), record("danh_nhan:2", short_info="B"), record("danh_nhan:3")])
    do_seed(connect, path, FakeEmbedder())
    ids_before = dict(query(connect, "SELECT source_key, id FROM figures"))

    write(path, [record("danh_nhan:1", short_info="A"),             # unchanged
                 record("danh_nhan:2", short_info="B đã sửa"),      # changed
                 record("danh_nhan:4", short_info="mới")])          # new; danh_nhan:3 vanished
    emb = FakeEmbedder()
    result = do_seed(connect, path, emb)
    assert (result.status, result.version, result.inserted, result.updated, result.deleted, result.embedded) == ("seeded", 2, 1, 1, 1, 2)
    assert sorted(len(c) for c in emb.calls) and sum(len(c) for c in emb.calls) == 2  # only changed + new are embedded
    rows = dict(query(connect, "SELECT source_key, short_info FROM figures"))
    assert rows == {"danh_nhan:1": "A", "danh_nhan:2": "B đã sửa", "danh_nhan:4": "mới"}
    ids_after = dict(query(connect, "SELECT source_key, id FROM figures"))
    assert ids_after["danh_nhan:1"] == ids_before["danh_nhan:1"] and ids_after["danh_nhan:2"] == ids_before["danh_nhan:2"]
    assert query(connect, "SELECT COUNT(*) FROM figure_embeddings") == ((3,),)
    assert query(connect, "SELECT version FROM dataset_meta") == ((2,),)


def test_dp14_embedding_down_changes_nothing(tmp_path, connect):
    path = tmp_path / "figures.json"
    write(path, [record("danh_nhan:1", short_info="A")])
    do_seed(connect, path, FakeEmbedder())
    snapshot = (query(connect, "SELECT source_key, short_info FROM figures"), query(connect, "SELECT version, sha256 FROM dataset_meta"),
                query(connect, "SELECT figure_id, vector FROM figure_embeddings"))

    write(path, [record("danh_nhan:1", short_info="A2"), record("danh_nhan:9")])
    with pytest.raises(SeedError, match="embedding-service unavailable"):
        do_seed(connect, path, FakeEmbedder(fail=True))
    assert (query(connect, "SELECT source_key, short_info FROM figures"), query(connect, "SELECT version, sha256 FROM dataset_meta"),
            query(connect, "SELECT figure_id, vector FROM figure_embeddings")) == snapshot


def test_invalid_file_is_rejected_before_any_write(tmp_path, connect):
    bad = record("danh_nhan:1")
    bad["unexpected"] = 1
    path = write(tmp_path / "figures.json", [bad])
    with pytest.raises(SeedError, match="unexpected"):
        do_seed(connect, path, FakeEmbedder())
    dup = write(tmp_path / "dup.json", [record("danh_nhan:1"), record("danh_nhan:1")])
    with pytest.raises(SeedError, match="danh_nhan:1"):
        do_seed(connect, dup, FakeEmbedder())
    assert query(connect, "SELECT COUNT(*) FROM figures") == ((0,),)


def test_model_change_reembeds_everything(tmp_path, connect):
    path = write(tmp_path / "figures.json", [record("danh_nhan:1"), record("danh_nhan:2")])
    do_seed(connect, path, FakeEmbedder())
    write(path, [record("danh_nhan:1"), record("danh_nhan:2"), record("danh_nhan:3")])
    emb = FakeEmbedder()
    result = seed(connect, path, emb, model="other-model", embed_max_chars=500)
    assert result.embedded == 3
    assert query(connect, "SELECT DISTINCT model FROM figure_embeddings") == (("other-model",),)


# ---- TcpEmbedder against a CTE1 server ----

def embed_server(dim=DIM, model=MODEL):
    def handler(frame, send):
        texts = frame.payload["texts"]
        send(Frame(MessageType.EMBED_RES, frame.request_id,
                   {"dim": dim, "model": model, "vectors": [struct.pack(f"<{dim}f", *([1.0] + [0.0] * (dim - 1))) for _ in texts]}))
    return serve("127.0.0.1", 0, 1 << 20, handler)


def test_tcp_embedder_batches_and_checks_model_and_dim():
    srv = embed_server()
    try:
        emb = TcpEmbedder("127.0.0.1", srv.port, timeout=5, max_payload=1 << 20, batch_size=2, model=MODEL, dim=DIM)
        vectors = emb.embed(["a", "b", "c"])
        assert len(vectors) == 3 and all(len(v) == 4 * DIM for v in vectors)
        with pytest.raises(EmbeddingUnavailable, match="model"):
            TcpEmbedder("127.0.0.1", srv.port, timeout=5, max_payload=1 << 20, batch_size=2, model="other", dim=DIM).embed(["a"])
        with pytest.raises(EmbeddingUnavailable, match="dim"):
            TcpEmbedder("127.0.0.1", srv.port, timeout=5, max_payload=1 << 20, batch_size=2, model=MODEL, dim=8).embed(["a"])
    finally:
        srv.close()


def test_tcp_embedder_refused_is_unavailable():
    import socket

    s = socket.socket()
    s.bind(("127.0.0.1", 0))
    port = s.getsockname()[1]
    s.close()
    with pytest.raises(EmbeddingUnavailable, match=f"127.0.0.1:{port}"):
        TcpEmbedder("127.0.0.1", port, timeout=1, max_payload=1 << 20, batch_size=2, model=MODEL, dim=DIM).embed(["a"])
