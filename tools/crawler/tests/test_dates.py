"""Acceptance tests for date parsing, merging and birth-year estimation (DataPipeline.md §4)."""
import pytest

from crawler.dates import estimate, merge_life, parse_life, parse_reign
from crawler.model import LifeDates, Reign, YearValue


@pytest.mark.parametrize(
    "text, expected",
    [
        ("1218–1277", LifeDates(birth=1218, death=1277)),
        ("1218-1277", LifeDates(birth=1218, death=1277)),  # ASCII hyphen accepted
        ("?–1427", LifeDates(death=1427)),
        ("1920–?", LifeDates(birth=1920)),
        ("1920–", LifeDates(birth=1920)),
        ("?–?", LifeDates()),
        ("", LifeDates()),
        ("   ", LifeDates()),
        ("?–179 TCN", LifeDates(death=-179)),
        ("c.240–137 TCN", LifeDates(birth=-240, death=-137, birth_circa=True)),  # TCN applies to both
        ("thế kỷ XV", LifeDates(century=15)),
        ("thế kỷ XVIII", LifeDates(century=18)),
        ("thế kỷ I", LifeDates(century=1)),
        ("thế kỷ IX", LifeDates(century=9)),
        ("thế kỷ III TCN", LifeDates(century=-3)),
        ("truyền thuyết", LifeDates(legendary=True)),
    ],
)
def test_parse_life(text, expected):
    assert parse_life(text) == expected


def test_parse_life_rejects_garbage():
    with pytest.raises(ValueError):
        parse_life("không rõ năm")


@pytest.mark.parametrize(
    "text, expected",
    [
        ("1225–1258", Reign(1225, 1258, "1225–1258")),
        ("2879–2794 TCN", Reign(-2879, -2794, "2879–2794 TCN")),
        ("1005", Reign(1005, 1005, "1005")),
        ("1619–1643, 1649–1662", Reign(1619, 1662, "1619–1643, 1649–1662")),  # DP-04
        (" 40–43 ", Reign(40, 43, "40–43")),
    ],
)
def test_parse_reign(text, expected):
    assert parse_reign(text) == expected


@pytest.mark.parametrize("text", ["", "   ", "không rõ"])
def test_parse_reign_rejects_empty_or_garbage(text):
    with pytest.raises(ValueError):
        parse_reign(text)


@pytest.mark.parametrize(
    "life, expected",
    [
        (LifeDates(birth=1218, death=1277), (1218, "exact")),
        (LifeDates(birth=1920), (1920, "exact")),
        (LifeDates(birth=-240, death=-137, birth_circa=True), (-240, "circa")),  # DP-05
        (LifeDates(century=15), (1430, "century")),  # DP-06: (c-1)*100 + 30
        (LifeDates(century=1), (30, "century")),
        (LifeDates(century=-3), (-270, "century")),  # BCE: -c*100 + 30
        (LifeDates(death=1427), (1367, "estimated")),  # DP-07: death - 60
        (LifeDates(death=-179), (-239, "estimated")),
        (LifeDates(legendary=True), (None, "legendary")),
        (LifeDates(), (None, "unknown")),
    ],
)
def test_estimate(life, expected):
    assert estimate(life) == expected


def test_merge_more_precise_wikidata_birth_wins():
    merged, conflicts = merge_life(LifeDates(century=15), YearValue(1442, "exact"), None)
    assert merged.birth == 1442 and not merged.birth_circa and merged.century is None
    assert conflicts == []


def test_merge_equal_precision_csv_wins_and_conflict_reported():
    merged, conflicts = merge_life(LifeDates(birth=1218, death=1277), YearValue(1219, "exact"), YearValue(1277, "exact"))
    assert merged.birth == 1218 and merged.death == 1277
    assert len(conflicts) == 1 and "1218" in conflicts[0] and "1219" in conflicts[0]


def test_merge_less_precise_wikidata_is_ignored():
    merged, conflicts = merge_life(LifeDates(birth=1385, death=1433), YearValue(1400, "century"), None)
    assert merged.birth == 1385
    assert conflicts == []


def test_merge_fills_missing_values_from_wikidata():
    merged, _ = merge_life(LifeDates(death=1427), YearValue(1380, "circa"), None)
    assert merged.birth == 1380 and merged.birth_circa and merged.death == 1427
    merged, _ = merge_life(LifeDates(birth=1920), None, YearValue(1990, "exact"))
    assert merged.death == 1990


def test_merge_death_conflict_csv_wins():
    merged, conflicts = merge_life(LifeDates(birth=1300, death=1357), None, YearValue(1358, "exact"))
    assert merged.death == 1357
    assert len(conflicts) == 1


def test_merge_keeps_legendary():
    merged, conflicts = merge_life(LifeDates(legendary=True), None, None)
    assert merged.legendary and conflicts == []
