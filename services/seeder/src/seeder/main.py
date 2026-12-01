"""`seed` entry point: settings from config.json + environment (ADR 0013), one summary line, red line on failure."""
from __future__ import annotations

import os
import sys
from pathlib import Path

import pymysql
from cte_config import CONFIG_FILE_VARIABLE, Config, or_exit

from seeder.core import SeedError, seed
from seeder.embed import TcpEmbedder


def _setup():
    config = Config.from_environment()
    base_dir = Path(os.environ[CONFIG_FILE_VARIABLE]).resolve().parent
    figures = (base_dir / config.str("seeder.figuresFile")).resolve()
    db = dict(
        host=config.str("seeder.db.host"),
        port=config.int("seeder.db.port"),
        database=config.str("seeder.db.name"),
        user=config.str("seeder.db.user"),
        password=config.secret("DB_APP_RW_PASSWORD"),
    )
    embedder = TcpEmbedder(
        config.str("seeder.embedding.host"),
        config.int("seeder.embedding.port"),
        timeout=config.float("seeder.embedding.timeoutSeconds"),
        max_payload=config.int("protocol.maxPayloadBytes"),
        batch_size=config.int("seeder.embedding.batchSize"),
        model=config.str("seeder.embedding.model"),
        dim=config.int("seeder.embedding.dim"),
    )
    return figures, db, embedder, config.str("seeder.embedding.model"), config.int("seeder.embedding.maxChars")


def main() -> int:
    figures, db, embedder, model, max_chars = or_exit(_setup)

    def connect():
        return pymysql.connect(**db, autocommit=False, charset="utf8mb4")

    try:
        result = seed(connect, figures, embedder, model=model, embed_max_chars=max_chars)
    except (SeedError, pymysql.err.OperationalError) as exc:
        print(f"\x1b[31mSeed failed: {exc}; nothing changed\x1b[0m", file=sys.stderr)
        return 1
    if result.status == "unchanged":
        print(f"Dataset unchanged (version {result.version}); nothing to do.")
    else:
        print(f"Seeded dataset version {result.version}: {result.inserted} inserted, {result.updated} updated, "
              f"{result.deleted} deleted, {result.embedded} embedded.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
