"""Impossible Wikidata years are dropped and reported, never allowed to abort the whole crawl.

Real case (2026-12-01 live crawl): Wikidata gives Âu Cơ birth +2825 and death +2520 (CE, future, death before birth).
"""
from test_pipeline import AU_CO, FakeClient, NGO_SI_LIEN, by_key, do_run, pages

from crawler.model import YearValue


def test_future_and_inverted_wikidata_years_are_dropped_and_reported(tmp_path):
    p = pages()
    p[AU_CO] = p[AU_CO].__class__(**{**p[AU_CO].__dict__, "birth": YearValue(2825, "exact"), "death": YearValue(2520, "exact")})
    result, out = do_run(tmp_path, client=FakeClient(p))
    au_co = by_key(result)["danh_nhan:1"]
    assert (au_co.birth_year, au_co.death_year) == (None, None)
    notes = [d for k, d in result.conflicts if k == "danh_nhan:1"]
    assert any("2825" in d and "Wikidata" in d for d in notes)
    assert "2825" in (out / "crawl-report.md").read_text(encoding="utf-8")


def test_wikidata_death_before_birth_drops_both(tmp_path):
    p = pages()
    p[NGO_SI_LIEN] = p[NGO_SI_LIEN].__class__(**{**p[NGO_SI_LIEN].__dict__, "birth": YearValue(1400, "exact"), "death": YearValue(1300, "exact")})
    result, _ = do_run(tmp_path, client=FakeClient(p))
    nsl = by_key(result)["danh_nhan:3"]
    assert nsl.death_year is None
    assert nsl.birth_year != 1400  # Wikidata birth dropped too: CSV "thế kỷ XV" stays
    assert any(k == "danh_nhan:3" and "death before birth" in d for k, d in result.conflicts)


def test_plausible_wikidata_years_still_win(tmp_path):
    result, _ = do_run(tmp_path)
    assert by_key(result)["danh_nhan:4"].birth_year == 1228
