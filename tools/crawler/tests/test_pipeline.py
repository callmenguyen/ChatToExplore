"""Acceptance tests for the crawl pipeline (DataPipeline.md §3.1, §4; DP-01…DP-10). No network: a fake client."""
import json
from pathlib import Path

import pytest

from crawler.model import ImageInfo, ValidationError, WikiData, YearValue
from crawler.pipeline import run

FIX = Path(__file__).parent / "fixtures"
HUNG = "https://vi.wikipedia.org/wiki/H%C3%B9ng_V%C6%B0%C6%A1ng"
TRIEU_DA = "https://vi.wikipedia.org/wiki/Tri%E1%BB%87u_%C4%90%C3%A0"
TTT = "https://vi.wikipedia.org/wiki/Tr%E1%BA%A7n_Th%C3%A1i_T%C3%B4ng"
LTT = "https://vi.wikipedia.org/wiki/L%C3%AA_Th%E1%BA%A7n_T%C3%B4ng"
AU_CO = "https://vi.wikipedia.org/wiki/%C3%82u_C%C6%A1"
NGUYEN_BIEU = "https://vi.wikipedia.org/wiki/Nguy%E1%BB%85n_Bi%E1%BB%83u"
NGO_SI_LIEN = "https://vi.wikipedia.org/wiki/Ng%C3%B4_S%C4%A9_Li%C3%AAn"
THD = "https://vi.wikipedia.org/wiki/Tr%E1%BA%A7n_H%C6%B0ng_%C4%90%E1%BA%A1o"

LONG_SUMMARY = (
    "Trần Thái Tông là vị hoàng đế đầu tiên của triều đại nhà Trần trong lịch sử Việt Nam, trị vì từ năm 1225 đến năm 1258. "
    "Ông lên ngôi khi còn nhỏ tuổi nhờ sự sắp đặt của Trần Thủ Độ và trị vì trong hơn ba mươi năm. "
    "Dưới thời ông, Đại Việt đánh bại cuộc xâm lược lần thứ nhất của quân Mông Cổ vào năm 1258."
)
IMG = ImageInfo(
    url="https://upload.wikimedia.org/a.jpg",
    thumb_url="https://upload.wikimedia.org/thumb/a.jpg/320px-a.jpg",
    source_url="https://commons.wikimedia.org/wiki/File:A.jpg",
    author="Someone",
    license="CC BY-SA 4.0",
)


def wd(title, **kw):
    return WikiData(title=title, wikidata_id=kw.pop("qid", "Q1"), summary=kw.pop("summary", f"{title} là nhân vật lịch sử."),
                    detail_md=kw.pop("detail_md", f"## {title}\n\nNội dung."), **kw)


class FakeClient:
    def __init__(self, pages):
        self.pages = pages
        self.calls = []

    def fetch(self, wiki_url):
        self.calls.append(wiki_url)
        return self.pages.get(wiki_url)


def pages():
    return {
        HUNG: wd("Hùng Vương", qid="Q2"),
        TRIEU_DA: wd("Triệu Đà", qid="Q3"),
        TTT: wd("Trần Thái Tông", qid="Q4", summary=LONG_SUMMARY, detail_md="x" * 20000,
                birth=YearValue(1219, "exact"), death=YearValue(1277, "exact"), hometown="Thái Bình",
                aliases=("Trần Cảnh", "Thái Tông"), image=IMG),
        LTT: wd("Lê Thần Tông", qid="Q5"),
        AU_CO: wd("Âu Cơ", qid="Q6"),
        NGUYEN_BIEU: wd("Nguyễn Biểu", qid="Q7"),
        NGO_SI_LIEN: wd("Ngô Sĩ Liên", qid="Q8", birth=YearValue(1400, "exact")),
        THD: wd("Trần Hưng Đạo", qid="Q9", birth=YearValue(1228, "exact"), death=YearValue(1300, "exact")),
    }


def do_run(tmp_path, client=None, overrides=None, rulers="rulers.csv", figures="figures.csv", sub="out"):
    out = tmp_path / sub
    out.mkdir()
    result = run(FIX / rulers, FIX / figures, client or FakeClient(pages()), out, overrides=overrides, current_year=2026)
    return result, out


def by_key(result):
    return {r.source_key: r for r in result.records}


def test_dp01_counts_unresolved_and_outputs(tmp_path):
    result, out = do_run(tmp_path)
    keys = [r.source_key for r in result.records]
    # every ruler is kept (6), the unresolved figure (row 5) is dropped
    assert keys == [f"nguyen_thu:{i}" for i in range(1, 7)] + [f"danh_nhan:{i}" for i in range(1, 5)]
    unresolved = dict(result.unresolved)
    assert set(unresolved) == {"nguyen_thu:6", "danh_nhan:5"}
    assert all(reason for reason in unresolved.values())
    data = json.loads((out / "figures.json").read_text(encoding="utf-8"))
    assert [d["source_key"] for d in data] == keys
    report = (out / "crawl-report.md").read_text(encoding="utf-8")
    assert "nguyen_thu:6" in report and "danh_nhan:5" in report


def test_kind_and_csv_field_mapping(tmp_path):
    r = by_key(do_run(tmp_path)[0])
    ttt = r["nguyen_thu:4"]
    assert (ttt.kind, ttt.name, ttt.birth_name, ttt.title, ttt.dynasty) == ("ruler", "Trần Thái Tông", "Trần Cảnh", "Vua", "Nhà Trần")
    assert ttt.wiki_url == TTT and ttt.wikidata_id == "Q4"
    thd = r["danh_nhan:4"]
    assert (thd.kind, thd.name, thd.period) == ("figure", "Trần Hưng Đạo", "IV. Nhà Trần (1225–1400)")
    assert thd.short_info == "Đại tướng, ba lần đánh thắng quân Nguyên"  # figures: CSV description


def test_dp02_deterministic_output(tmp_path):
    _, out1 = do_run(tmp_path, sub="a")
    _, out2 = do_run(tmp_path, sub="b")
    assert (out1 / "figures.json").read_bytes() == (out2 / "figures.json").read_bytes()
    assert (out1 / "crawl-report.md").read_bytes() == (out2 / "crawl-report.md").read_bytes()
    assert (out1 / "figures.json").read_bytes().endswith(b"\n")


def test_dp03_hung_kings_share_url_but_are_distinct(tmp_path):
    r = by_key(do_run(tmp_path)[0])
    a, b = r["nguyen_thu:1"], r["nguyen_thu:2"]
    assert (a.name, b.name) == ("Hùng Quốc Vương", "Hùng Hoa Vương")
    assert (a.reign_start, a.reign_end, b.reign_start, b.reign_end) == (-2524, -2253, -2254, -1913)
    assert a.year_precision == b.year_precision == "legendary"
    assert a.birth_year_estimated is None and a.birth_year is None


def test_dp04_multiple_reigns(tmp_path):
    ltt = by_key(do_run(tmp_path)[0])["nguyen_thu:5"]
    assert (ltt.reign_start, ltt.reign_end, ltt.reign_text) == (1619, 1662, "1619–1643, 1649–1662")


def test_dp05_circa_bce(tmp_path):
    td = by_key(do_run(tmp_path)[0])["nguyen_thu:3"]
    assert (td.birth_year, td.death_year, td.year_precision, td.birth_year_estimated) == (-240, -137, "circa", -240)
    assert (td.reign_start, td.reign_end) == (-207, -137)


def test_dp06_century_refined_by_wikidata_and_dp07_estimated(tmp_path):
    r = by_key(do_run(tmp_path)[0])
    nsl = r["danh_nhan:3"]  # CSV "thế kỷ XV", Wikidata exact 1400 -> more precise wins
    assert (nsl.birth_year, nsl.year_precision, nsl.birth_year_estimated) == (1400, "exact", 1400)
    nb = r["danh_nhan:2"]  # "?–1413"
    assert (nb.birth_year, nb.death_year, nb.year_precision, nb.birth_year_estimated) == (None, 1413, "estimated", 1353)


def test_legendary_figure_has_no_anchor(tmp_path):
    au_co = by_key(do_run(tmp_path)[0])["danh_nhan:1"]
    assert (au_co.year_precision, au_co.birth_year_estimated) == ("legendary", None)


def test_conflict_reported_csv_wins(tmp_path):
    result, _ = do_run(tmp_path)
    ttt = by_key(result)["nguyen_thu:4"]
    assert ttt.birth_year == 1218
    assert any(k == "nguyen_thu:4" for k, _ in result.conflicts)


def test_wikidata_enrichment_and_text_limits(tmp_path):
    ttt = by_key(do_run(tmp_path)[0])["nguyen_thu:4"]
    assert ttt.hometown == "Thái Bình"
    assert ttt.other_names == "Trần Cảnh; Thái Tông"
    assert (ttt.image_url, ttt.image_thumb_url, ttt.image_source_url, ttt.image_author, ttt.image_license) == (
        IMG.url, IMG.thumb_url, IMG.source_url, IMG.author, IMG.license)
    # rulers: short info from the Wikipedia summary, cut at a sentence boundary, <= 200 chars
    assert ttt.short_info and len(ttt.short_info) <= 200
    assert LONG_SUMMARY.startswith(ttt.short_info) and ttt.short_info.endswith(".")
    assert ttt.detail_md and len(ttt.detail_md) <= 12000


def test_dp09_row_without_url_is_unresolved_but_ruler_kept(tmp_path):
    result, _ = do_run(tmp_path)
    ninh = by_key(result)["nguyen_thu:6"]
    assert ninh.wiki_url is None and ninh.reign_start == 1725 and ninh.birth_year == 1697
    assert "nguyen_thu:6" in dict(result.unresolved)


def test_dp10_overrides_win_and_resolve_rows(tmp_path):
    ov = tmp_path / "overrides.json"
    ov.write_text(json.dumps({
        "danh_nhan:2": {"birth_year": 1350, "year_precision": "exact", "birth_year_estimated": 1350},
        "danh_nhan:5": {"short_info": "Bổ sung thủ công", "wiki_url": "https://example.org/source"},
        "nguyen_thu:4": {"hometown": "Nam Định"},
    }, ensure_ascii=False), encoding="utf-8")
    result, _ = do_run(tmp_path, overrides=ov)
    r = by_key(result)
    assert (r["danh_nhan:2"].birth_year, r["danh_nhan:2"].year_precision, r["danh_nhan:2"].birth_year_estimated) == (1350, "exact", 1350)
    assert r["nguyen_thu:4"].hometown == "Nam Định"
    assert r["danh_nhan:5"].short_info == "Bổ sung thủ công" and r["danh_nhan:5"].birth_year == 1900
    assert "danh_nhan:5" not in dict(result.unresolved)


def test_override_for_unknown_key_fails(tmp_path):
    ov = tmp_path / "overrides.json"
    ov.write_text(json.dumps({"danh_nhan:999": {"name": "X"}}), encoding="utf-8")
    with pytest.raises(ValidationError, match="danh_nhan:999"):
        do_run(tmp_path, overrides=ov)


def test_dp08_death_before_birth_fails_and_writes_nothing(tmp_path):
    with pytest.raises(ValidationError, match="nguyen_thu:1"):
        do_run(tmp_path, rulers="rulers_bad_dates.csv")
    assert list((tmp_path / "out").iterdir()) == []


def _tmp_csv(tmp_path, name, body):
    src = (FIX / "rulers.csv").read_text(encoding="utf-8").splitlines()[0]
    p = tmp_path / name
    p.write_text(src + "\n" + body + "\n", encoding="utf-8")
    return p


def test_ruler_without_reign_fails(tmp_path):
    p = _tmp_csv(tmp_path, "r.csv", "1,Nhà Trần,Vua,Vua Thiếu Trị Vì,Trần A,1300–1350,,")
    out = tmp_path / "o"
    out.mkdir()
    with pytest.raises(ValidationError, match="nguyen_thu:1"):
        run(p, FIX / "figures.csv", FakeClient(pages()), out, overrides=None, current_year=2026)
    assert list(out.iterdir()) == []


def test_year_in_future_fails(tmp_path):
    p = _tmp_csv(tmp_path, "r.csv", "1,Nhà Trần,Vua,Vua Tương Lai,Trần B,1300–3000,1320–1330,")
    out = tmp_path / "o"
    out.mkdir()
    with pytest.raises(ValidationError, match="nguyen_thu:1"):
        run(p, FIX / "figures.csv", FakeClient(pages()), out, overrides=None, current_year=2026)


def test_duplicate_source_key_fails(tmp_path):
    p = _tmp_csv(tmp_path, "r.csv", "1,Nhà Trần,Vua,Vua A,Trần C,1300–1350,1320–1330,\n1,Nhà Trần,Vua,Vua B,Trần D,1301–1351,1331–1340,")
    out = tmp_path / "o"
    out.mkdir()
    with pytest.raises(ValidationError, match="nguyen_thu:1"):
        run(p, FIX / "figures.csv", FakeClient(pages()), out, overrides=None, current_year=2026)


def test_client_errors_propagate_and_write_nothing(tmp_path):
    class Boom:
        def fetch(self, wiki_url):
            raise RuntimeError("network down")

    out = tmp_path / "o"
    out.mkdir()
    with pytest.raises(RuntimeError, match="network down"):
        run(FIX / "rulers.csv", FIX / "figures.csv", Boom(), out, overrides=None, current_year=2026)
    assert list(out.iterdir()) == []
