"""The committed dataset must fit the schema: a long alias list or Commons attribution once failed the seed
only after every embedding had been computed (found by the first `docker compose up`)."""
import json
from pathlib import Path

from test_acceptance import MODEL, FakeEmbedder, connect, mysql, query  # noqa: F401  (pytest fixtures)

from seeder.core import seed

DATASET = Path(__file__).resolve().parents[3] / "data" / "figures.json"


def test_committed_dataset_seeds_into_the_migrated_schema(connect):
    records = json.loads(DATASET.read_text(encoding="utf-8"))
    result = seed(connect, DATASET, FakeEmbedder(), model=MODEL, embed_max_chars=500)
    assert result.status == "seeded"
    assert result.inserted == len(records)
    assert query(connect, "SELECT COUNT(*) FROM figures WHERE kind = 'ruler'")[0][0] == 147
    longest_alias = max((r["other_names"] or "" for r in records), key=len)
    assert query(connect, "SELECT MAX(CHAR_LENGTH(other_names)) FROM figures")[0][0] == len(longest_alias)
