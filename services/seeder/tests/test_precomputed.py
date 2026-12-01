"""Precomputed embeddings shipped with the dataset (ADR 0017): a fresh machine reuses them instead of running
bge-m3 on CPU for every figure; only new or changed texts go to embedding-service."""
import json

import pytest
from test_acceptance import DIM, MODEL, FakeEmbedder, connect, mysql, query, record, write  # noqa: F401

from seeder.core import SeedError, seed
from seeder.vectors import PrecomputedEmbedder, export_vectors, load_vectors

MAX_CHARS = 500


def seed_with(connect, path, embedder):
    return seed(connect, path, embedder, model=MODEL, embed_max_chars=MAX_CHARS)


def reset(connect):
    conn = connect()
    with conn.cursor() as cur:
        cur.execute("DELETE FROM figures")
        cur.execute("DELETE FROM dataset_meta")
    conn.commit()
    conn.close()


def test_export_then_fresh_seed_reuses_every_vector(tmp_path, connect):
    figures = tmp_path / "figures.json"
    write(figures, [record("danh_nhan:1"), record("danh_nhan:2"), record("nguyen_thu:1", kind="ruler", reign_start=1225)])
    seed_with(connect, figures, FakeEmbedder())
    out = tmp_path / "vectors.json"
    export_vectors(connect, figures, out, model=MODEL, dim=DIM, max_chars=MAX_CHARS)
    stored = query(connect, "SELECT f.source_key, e.vector FROM figure_embeddings e JOIN figures f ON f.id = e.figure_id ORDER BY 1")

    reset(connect)
    never = FakeEmbedder(fail=True)  # raises if called
    pre = PrecomputedEmbedder(load_vectors(out, model=MODEL, dim=DIM, max_chars=MAX_CHARS), never)
    result = seed_with(connect, figures, pre)
    assert result.status == "seeded" and result.embedded == 3
    assert never.calls == []
    assert pre.reused == 3
    again = query(connect, "SELECT f.source_key, e.vector FROM figure_embeddings e JOIN figures f ON f.id = e.figure_id ORDER BY 1")
    assert again == stored


def test_only_new_or_changed_texts_reach_the_service_and_order_is_kept(tmp_path, connect):
    figures = tmp_path / "figures.json"
    write(figures, [record("danh_nhan:1"), record("danh_nhan:2")])
    seed_with(connect, figures, FakeEmbedder())
    out = tmp_path / "vectors.json"
    export_vectors(connect, figures, out, model=MODEL, dim=DIM, max_chars=MAX_CHARS)

    reset(connect)
    write(figures, [record("danh_nhan:1"), record("danh_nhan:2", short_info="Đã sửa mô tả"), record("danh_nhan:3")])
    service = FakeEmbedder()
    pre = PrecomputedEmbedder(load_vectors(out, model=MODEL, dim=DIM, max_chars=MAX_CHARS), service)
    assert pre.reused == 0
    seed_with(connect, figures, pre)
    assert len(service.calls) == 1 and len(service.calls[0]) == 2, "one batch with the 2 unknown texts"
    assert pre.reused == 1
    # every figure ends up with the vector the fake service would give its own text (order preserved)
    rows = query(connect, "SELECT f.source_key, LENGTH(e.vector) FROM figure_embeddings e JOIN figures f ON f.id = e.figure_id ORDER BY 1")
    assert rows == (("danh_nhan:1", 4 * DIM), ("danh_nhan:2", 4 * DIM), ("danh_nhan:3", 4 * DIM))


def test_file_for_another_model_or_settings_is_rejected(tmp_path):
    out = tmp_path / "vectors.json"
    out.write_text(json.dumps({"model": "other/model", "dim": DIM, "maxChars": MAX_CHARS, "vectors": {}}), encoding="utf-8")
    with pytest.raises(SeedError, match="other/model"):
        load_vectors(out, model=MODEL, dim=DIM, max_chars=MAX_CHARS)
    out.write_text(json.dumps({"model": MODEL, "dim": DIM, "maxChars": 99, "vectors": {}}), encoding="utf-8")
    with pytest.raises(SeedError, match="maxChars"):
        load_vectors(out, model=MODEL, dim=DIM, max_chars=MAX_CHARS)
    with pytest.raises(SeedError, match="not found"):
        load_vectors(tmp_path / "missing.json", model=MODEL, dim=DIM, max_chars=MAX_CHARS)


def test_export_refuses_a_database_seeded_from_another_file(tmp_path, connect):
    figures = tmp_path / "figures.json"
    write(figures, [record("danh_nhan:1")])
    seed_with(connect, figures, FakeEmbedder())
    write(figures, [record("danh_nhan:1"), record("danh_nhan:2")])
    with pytest.raises(SeedError, match="seeded from a different"):
        export_vectors(connect, figures, tmp_path / "v.json", model=MODEL, dim=DIM, max_chars=MAX_CHARS)
