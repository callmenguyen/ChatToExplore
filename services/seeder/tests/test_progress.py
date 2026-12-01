"""Embedding the whole dataset on CPU takes minutes: the seeder reports progress after every batch."""
from test_acceptance import DIM, MODEL, embed_server

from seeder.embed import TcpEmbedder


def test_progress_line_after_each_batch(capsys):
    srv = embed_server()
    try:
        TcpEmbedder("127.0.0.1", srv.port, timeout=5, max_payload=1 << 20, batch_size=2, model=MODEL, dim=DIM).embed(["a", "b", "c"])
    finally:
        srv.close()
    assert capsys.readouterr().out.splitlines() == ["Embedded 2/3 texts", "Embedded 3/3 texts"]
