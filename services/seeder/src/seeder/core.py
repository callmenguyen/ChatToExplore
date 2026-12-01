"""Idempotent load of figures.json + embeddings (DataPipeline §3.3).

Order matters for DP-14: embeddings are fetched before the write transaction, so an embedding failure changes nothing.
"""
from __future__ import annotations

import hashlib
import json
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable, Protocol

from seeder.embed import EmbeddingUnavailable

COLUMNS: tuple[str, ...] = (
    "source_key", "kind", "name", "birth_name", "other_names", "title", "dynasty", "period", "category",
    "birth_year", "death_year", "year_precision", "birth_year_estimated", "reign_start", "reign_end", "reign_text",
    "hometown", "short_info", "detail_md", "image_url", "image_thumb_url", "image_source_url", "image_author",
    "image_license", "wiki_url", "wikidata_id",
)
_TEXT_FIELDS = ("name", "other_names", "title", "dynasty", "period", "category", "reign_text", "short_info", "detail_md")


class SeedError(Exception):
    """The seed did not happen; the database is unchanged."""


class Embedder(Protocol):
    def embed(self, texts: list[str]) -> list[bytes]: ...


@dataclass(frozen=True)
class SeedResult:
    status: str  # "seeded" | "unchanged"
    version: int
    inserted: int = 0
    updated: int = 0
    deleted: int = 0
    embedded: int = 0


def embedding_text(record: dict[str, Any], max_chars: int) -> str:
    parts = [str(record[f]).strip() for f in _TEXT_FIELDS if record.get(f) is not None and str(record[f]).strip()]
    return "\n".join(parts)[:max_chars]


def _load_records(path: Path) -> tuple[bytes, list[dict[str, Any]]]:
    raw = path.read_bytes()
    try:
        data = json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise SeedError(f"{path} is not valid UTF-8 JSON ({exc})") from exc
    if not isinstance(data, list):
        raise SeedError(f"{path} must contain a JSON array")
    expected = set(COLUMNS)
    seen: set[str] = set()
    for i, rec in enumerate(data):
        if not isinstance(rec, dict):
            raise SeedError(f"{path}: item {i} is not an object")
        keys = set(rec)
        if keys != expected:
            extra, missing = sorted(keys - expected), sorted(expected - keys)
            raise SeedError(f"{path}: item {i} ({rec.get('source_key')}) has unexpected keys {extra} / missing keys {missing}")
        key = rec["source_key"]
        if key in seen:
            raise SeedError(f"{path}: duplicate source_key {key}")
        seen.add(key)
    return raw, data


def seed(connect: Callable[[], Any], figures_path: Path, embedder: Embedder, *, model: str, embed_max_chars: int) -> SeedResult:
    raw, records = _load_records(Path(figures_path))
    sha = hashlib.sha256(raw).hexdigest()

    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT version, sha256 FROM dataset_meta WHERE id = 1")
            meta = cur.fetchone()
            if meta is not None and meta[1] == sha:
                conn.rollback()
                return SeedResult(status="unchanged", version=meta[0])

            cur.execute(f"SELECT {', '.join(COLUMNS)} FROM figures")
            current = {row[0]: dict(zip(COLUMNS, row)) for row in cur.fetchall()}
            cur.execute("SELECT f.source_key, e.model FROM figure_embeddings e JOIN figures f ON f.id = e.figure_id")
            stored_model = dict(cur.fetchall())
        conn.rollback()  # end the read snapshot; nothing written yet

        incoming = {r["source_key"]: r for r in records}
        new_keys = [k for k in incoming if k not in current]
        changed_keys = [k for k in incoming if k in current and current[k] != incoming[k]]
        vanished = [k for k in current if k not in incoming]
        need_embedding = [
            k for k in incoming
            if k not in current
            or stored_model.get(k) != model
            or embedding_text(current[k], embed_max_chars) != embedding_text(incoming[k], embed_max_chars)
        ]

        try:
            vectors = embedder.embed([embedding_text(incoming[k], embed_max_chars) for k in need_embedding]) if need_embedding else []
        except EmbeddingUnavailable as exc:
            raise SeedError(str(exc)) from exc
        if len(vectors) != len(need_embedding):
            raise SeedError(f"embedder returned {len(vectors)} vectors for {len(need_embedding)} texts")

        placeholders = ", ".join(["%s"] * len(COLUMNS))
        updates = ", ".join(f"{c} = VALUES({c})" for c in COLUMNS if c != "source_key")
        upsert_sql = f"INSERT INTO figures ({', '.join(COLUMNS)}) VALUES ({placeholders}) ON DUPLICATE KEY UPDATE {updates}"
        try:
            with conn.cursor() as cur:
                for k in new_keys + changed_keys:
                    cur.execute(upsert_sql, [incoming[k][c] for c in COLUMNS])
                for k in vanished:
                    cur.execute("DELETE FROM figures WHERE source_key = %s", (k,))
                for k, vec in zip(need_embedding, vectors):
                    cur.execute(
                        "INSERT INTO figure_embeddings (figure_id, vector, model) "
                        "SELECT id, %s, %s FROM figures WHERE source_key = %s "
                        "ON DUPLICATE KEY UPDATE vector = VALUES(vector), model = VALUES(model)",
                        (vec, model, k),
                    )
                version = 1 if meta is None else meta[0] + 1
                cur.execute(
                    "INSERT INTO dataset_meta (id, version, sha256) VALUES (1, %s, %s) "
                    "ON DUPLICATE KEY UPDATE version = VALUES(version), sha256 = VALUES(sha256)",
                    (version, sha),
                )
            conn.commit()
        except Exception as exc:
            conn.rollback()
            raise SeedError(f"database write failed ({exc})") from exc
        return SeedResult(status="seeded", version=version, inserted=len(new_keys), updated=len(changed_keys),
                          deleted=len(vanished), embedded=len(need_embedding))
    finally:
        conn.close()
