"""An override's wiki_url is also the URL the crawler fetches, so a row without a CSV link gets full data (DP-09)."""
import json

from test_pipeline import FakeClient, by_key, do_run, pages, wd

CHU = "https://vi.wikipedia.org/wiki/Nguy%E1%BB%85n_Ph%C3%BAc_Ch%C3%BA"


def test_override_wiki_url_is_fetched(tmp_path):
    p = pages()
    p[CHU] = wd("Nguyễn Phúc Chú", qid="Q1062945", summary="Nguyễn Phúc Chú là vị chúa Nguyễn thứ bảy.")
    client = FakeClient(p)
    ov = tmp_path / "overrides.json"
    ov.write_text(json.dumps({"nguyen_thu:6": {"wiki_url": CHU}}), encoding="utf-8")
    result, _ = do_run(tmp_path, client=client, overrides=ov)
    rec = by_key(result)["nguyen_thu:6"]
    assert CHU in client.calls
    assert rec.wiki_url == CHU
    assert rec.wikidata_id == "Q1062945"
    assert rec.detail_md and rec.short_info == "Nguyễn Phúc Chú là vị chúa Nguyễn thứ bảy."
    assert "nguyen_thu:6" not in dict(result.unresolved)
