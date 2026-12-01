"""Entry points (settings from config.json + environment, ADR 0013):

- `seed`: load the dataset; vectors come from the precomputed file when the text is unchanged (ADR 0017),
  the rest from embedding-service. One summary line; a red line on failure.
- `export-embeddings [--out PATH]`: write the vectors of the seeded database to the precomputed file.
"""
from __future__ import annotations

import argparse
import os
import sys
from dataclasses import dataclass
from pathlib import Path

import pymysql
from cte_config import CONFIG_FILE_VARIABLE, Config, or_exit

from seeder.core import SeedError, seed
from seeder.embed import TcpEmbedder
from seeder.vectors import PrecomputedEmbedder, export_vectors, load_vectors


@dataclass(frozen=True)
class Settings:
    figures: Path
    embeddings_file: Path
    db: dict
    model: str
    dim: int
    max_chars: int
    embedder: TcpEmbedder

    def connect(self):
        return pymysql.connect(**self.db, autocommit=False, charset="utf8mb4")


def _settings() -> Settings:
    config = Config.from_environment()
    base_dir = Path(os.environ[CONFIG_FILE_VARIABLE]).resolve().parent
    model, dim = config.str("seeder.embedding.model"), config.int("seeder.embedding.dim")
    return Settings(
        figures=(base_dir / config.str("seeder.figuresFile")).resolve(),
        embeddings_file=(base_dir / config.str("seeder.embeddingsFile")).resolve(),
        db=dict(
            host=config.str("seeder.db.host"),
            port=config.int("seeder.db.port"),
            database=config.str("seeder.db.name"),
            user=config.str("seeder.db.user"),
            password=config.secret("DB_APP_RW_PASSWORD"),
        ),
        model=model,
        dim=dim,
        max_chars=config.int("seeder.embedding.maxChars"),
        embedder=TcpEmbedder(
            config.str("seeder.embedding.host"),
            config.int("seeder.embedding.port"),
            timeout=config.float("seeder.embedding.timeoutSeconds"),
            max_payload=config.int("protocol.maxPayloadBytes"),
            batch_size=config.int("seeder.embedding.batchSize"),
            model=model,
            dim=dim,
        ),
    )


def _fail(prefix: str, exc: Exception) -> int:
    print(f"\x1b[31m{prefix}: {exc}\x1b[0m", file=sys.stderr)
    return 1


def main() -> int:
    s = or_exit(_settings)
    try:
        embedder = PrecomputedEmbedder(load_vectors(s.embeddings_file, model=s.model, dim=s.dim, max_chars=s.max_chars),
                                       s.embedder)
        result = seed(s.connect, s.figures, embedder, model=s.model, embed_max_chars=s.max_chars)
    except (SeedError, pymysql.err.OperationalError) as exc:
        return _fail("Seed failed", f"{exc}; nothing changed")
    if result.status == "unchanged":
        print(f"Dataset unchanged (version {result.version}); nothing to do.")
    else:
        print(f"Seeded dataset version {result.version}: {result.inserted} inserted, {result.updated} updated, "
              f"{result.deleted} deleted, {result.embedded} embedded ({embedder.reused} from the precomputed file).")
    return 0


def export_main() -> int:
    parser = argparse.ArgumentParser(prog="export-embeddings", description=__doc__.splitlines()[0])
    parser.add_argument("--out", type=Path, help="write here instead of seeder.embeddingsFile")
    args = parser.parse_args()
    s = or_exit(_settings)
    out = args.out or s.embeddings_file
    try:
        count = export_vectors(s.connect, s.figures, out, model=s.model, dim=s.dim, max_chars=s.max_chars)
    except (SeedError, pymysql.err.OperationalError) as exc:
        return _fail("Export failed", exc)
    print(f"Wrote {count} {s.model} vectors to {out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
