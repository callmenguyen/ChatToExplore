"""Precomputed embeddings shipped with the dataset (ADR 0017).

File layout: {"model", "dim", "maxChars", "vectors": {sha256(embedding text): base64(float32 LE)}}. Keys are
hashes of the exact text that was embedded, so a vector is reused only for an unchanged text.
"""
from __future__ import annotations

import base64
import hashlib
import json
from pathlib import Path
from typing import Any, Callable

from seeder.core import Embedder, SeedError, _load_records, embedding_text


def text_key(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def load_vectors(path: Path, *, model: str, dim: int, max_chars: int) -> dict[str, bytes]:
    path = Path(path)
    if not path.is_file():
        raise SeedError(f"precomputed embeddings file not found: {path} (create it with export-embeddings)")
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise SeedError(f"{path} is not valid UTF-8 JSON ({exc})") from exc
    expected = {"model": model, "dim": dim, "maxChars": max_chars}
    for field, value in expected.items():
        if data.get(field) != value:
            raise SeedError(f"{path} was made with {field}={data.get(field)!r}, config has {value!r}; "
                            "regenerate it with export-embeddings")
    vectors = {key: base64.b64decode(b64) for key, b64 in data["vectors"].items()}
    bad = [k for k, v in vectors.items() if len(v) != 4 * dim]
    if bad:
        raise SeedError(f"{path}: {len(bad)} vectors do not have {dim} float32 values")
    return vectors


class PrecomputedEmbedder:
    """Answers from the file when the exact text is known; sends only the rest to the service, in one call."""

    def __init__(self, vectors: dict[str, bytes], service: Embedder):
        self.vectors = vectors
        self.service = service
        self.reused = 0

    def embed(self, texts: list[str]) -> list[bytes]:
        keys = [text_key(t) for t in texts]
        missing = [t for t, k in zip(texts, keys) if k not in self.vectors]
        self.reused = len(texts) - len(missing)
        print(f"Reusing {self.reused} precomputed vectors; {len(missing)} texts go to embedding-service", flush=True)
        computed = iter(self.service.embed(missing) if missing else [])
        return [self.vectors[k] if k in self.vectors else next(computed) for k in keys]


def export_vectors(connect: Callable[[], Any], figures_path: Path, out_path: Path, *, model: str, dim: int,
                   max_chars: int) -> int:
    """Writes the vectors of a database seeded from exactly this figures file; returns how many were written."""
    raw, records = _load_records(Path(figures_path))
    sha = hashlib.sha256(raw).hexdigest()
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT sha256 FROM dataset_meta WHERE id = 1")
            meta = cur.fetchone()
            if meta is None or meta[0] != sha:
                raise SeedError(f"the database was seeded from a different {figures_path}; seed it first")
            cur.execute("SELECT f.source_key, e.vector FROM figure_embeddings e JOIN figures f ON f.id = e.figure_id "
                        "WHERE e.model = %s", (model,))
            stored = dict(cur.fetchall())
        conn.rollback()
    finally:
        conn.close()
    missing = [r["source_key"] for r in records if r["source_key"] not in stored]
    if missing:
        raise SeedError(f"{len(missing)} figures have no {model} vector in the database (e.g. {missing[0]})")
    vectors = {text_key(embedding_text(r, max_chars)): base64.b64encode(stored[r["source_key"]]).decode("ascii")
               for r in records}
    payload = {"model": model, "dim": dim, "maxChars": max_chars, "vectors": dict(sorted(vectors.items()))}
    Path(out_path).write_text(json.dumps(payload, indent=0, separators=(",", ":")) + "\n", encoding="utf-8")
    return len(vectors)
