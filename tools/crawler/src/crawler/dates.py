"""Date parsing, merging, and birth-year estimation for ChatToExplore."""
from __future__ import annotations

import re

from crawler.model import LifeDates, Precision, Reign, YearValue

_DASH_RE = r"[–—-]"
_ROMAN_MAP = {"I": 1, "V": 5, "X": 10, "L": 50, "C": 100, "D": 500, "M": 1000}
_CENTURY_RE = re.compile(r"^thế\s+kỷ\s+([IVXLCDM]+)(\s+TCN)?$", re.IGNORECASE)
_LIFE_RANGE_RE = re.compile(
    rf"^(?P<b_circa>c\.\s*|khoảng\s+)?(?P<birth>\?|\d+)?"
    rf"(?:\s*(?P<b_tcn>TCN))?\s*{_DASH_RE}\s*"
    rf"(?P<d_circa>c\.\s*|khoảng\s+)?(?P<death>\?|\d+)?"
    rf"(?:\s*(?P<tcn>TCN))?$",
    re.IGNORECASE,
)
_REIGN_SEG_RE = re.compile(
    rf"^(?P<start>\d+)(?:\s*(?P<s_tcn>TCN))?"
    rf"(?:\s*{_DASH_RE}\s*(?P<end>\d+))?"
    rf"(?:\s*(?P<tcn>TCN))?$",
    re.IGNORECASE,
)
_PRECISION_RANK: dict[str, int] = {"century": 1, "circa": 2, "exact": 3}


def _parse_roman(roman: str) -> int:
    total = 0
    prev = 0
    for ch in reversed(roman.upper()):
        val = _ROMAN_MAP.get(ch)
        if val is None:
            raise ValueError(f"Invalid Roman numeral: {roman!r}")
        if val < prev:
            total -= val
        else:
            total += val
            prev = val
    if total <= 0:
        raise ValueError(f"Invalid Roman numeral: {roman!r}")
    return total


def parse_life(text: str) -> LifeDates:
    """Parse a CSV 'Sinh – mất' cell into LifeDates. Raises ValueError if unparseable."""
    s = text.strip()
    if not s:
        return LifeDates()
    if s.lower() == "truyền thuyết":
        return LifeDates(legendary=True)

    m_cent = _CENTURY_RE.match(s)
    if m_cent:
        c = _parse_roman(m_cent.group(1))
        if m_cent.group(2):
            c = -c
        return LifeDates(century=c)

    m = _LIFE_RANGE_RE.match(s)
    if not m:
        raise ValueError(f"Unparseable life dates: {text!r}")

    b_raw, d_raw = m.group("birth"), m.group("death")
    if b_raw is None and d_raw is None:
        raise ValueError(f"Unparseable life dates: {text!r}")

    trailing_tcn = bool(m.group("tcn"))
    birth = int(b_raw) if b_raw and b_raw != "?" else None
    death = int(d_raw) if d_raw and d_raw != "?" else None

    if birth is not None and (m.group("b_tcn") or trailing_tcn):
        birth = -birth
    if death is not None and trailing_tcn:
        death = -death

    birth_circa = bool(m.group("b_circa")) and birth is not None
    return LifeDates(birth=birth, death=death, birth_circa=birth_circa)


def parse_reign(text: str) -> Reign:
    """Parse a CSV 'Trị vì' cell into Reign. Raises ValueError if empty or unparseable."""
    raw = text.strip()
    if not raw:
        raise ValueError("Empty reign text")

    segments = [seg.strip() for seg in re.split(r"[,;]", raw) if seg.strip()]
    if not segments:
        raise ValueError(f"Unparseable reign: {text!r}")

    starts: list[int] = []
    ends: list[int] = []
    for seg in segments:
        m = _REIGN_SEG_RE.match(seg)
        if not m:
            raise ValueError(f"Unparseable reign segment {seg!r} in {text!r}")
        start = int(m.group("start"))
        end = int(m.group("end")) if m.group("end") is not None else start
        trailing_tcn = bool(m.group("tcn"))
        if m.group("s_tcn") or trailing_tcn:
            start = -start
        if trailing_tcn:
            end = -end
        starts.append(start)
        ends.append(end)

    return Reign(start=starts[0], end=ends[-1], text=raw)


def estimate(life: LifeDates) -> tuple[int | None, Precision]:
    """Compute (birth_year_estimated, year_precision) from LifeDates."""
    if life.legendary:
        return None, "legendary"
    if life.birth is not None:
        return life.birth, ("circa" if life.birth_circa else "exact")
    if life.century is not None:
        c = life.century
        est = (c - 1) * 100 + 30 if c > 0 else c * 100 + 30
        return est, "century"
    if life.death is not None:
        return life.death - 60, "estimated"
    return None, "unknown"


def _year_to_century(year: int) -> int:
    if year > 0:
        return (year - 1) // 100 + 1
    if year < 0:
        return -((-year - 1) // 100 + 1)
    return 1


def merge_life(
    csv_life: LifeDates,
    wd_birth: YearValue | None,
    wd_death: YearValue | None,
) -> tuple[LifeDates, list[str]]:
    """Merge CSV life dates with Wikidata birth/death YearValues.

    More precise value wins; equal precision and different values -> CSV wins + conflict.
    """
    conflicts: list[str] = []

    birth = csv_life.birth
    birth_circa = csv_life.birth_circa
    century = csv_life.century

    if csv_life.birth is not None:
        csv_b_prec = _PRECISION_RANK["circa" if csv_life.birth_circa else "exact"]
    elif csv_life.century is not None:
        csv_b_prec = _PRECISION_RANK["century"]
    else:
        csv_b_prec = 0

    if wd_birth is not None:
        wd_b_prec = _PRECISION_RANK[wd_birth.precision]
        if wd_b_prec > csv_b_prec:
            if wd_birth.precision == "century":
                birth = None
                birth_circa = False
                century = _year_to_century(wd_birth.year)
            else:
                birth = wd_birth.year
                birth_circa = wd_birth.precision == "circa"
                century = None
        elif wd_b_prec == csv_b_prec and csv_b_prec > 0:
            if wd_birth.precision == "century":
                wd_c = _year_to_century(wd_birth.year)
                if century != wd_c:
                    conflicts.append(f"birth century: CSV {century} vs Wikidata {wd_c}")
            elif birth != wd_birth.year:
                conflicts.append(f"birth year: CSV {birth} vs Wikidata {wd_birth.year}")

    death = csv_life.death
    csv_d_prec = _PRECISION_RANK["exact"] if csv_life.death is not None else 0
    if wd_death is not None:
        wd_d_prec = _PRECISION_RANK[wd_death.precision]
        if wd_d_prec > csv_d_prec:
            if wd_death.precision in ("exact", "circa"):
                death = wd_death.year
        elif wd_d_prec == csv_d_prec and csv_d_prec > 0:
            if death != wd_death.year:
                conflicts.append(f"death year: CSV {death} vs Wikidata {wd_death.year}")

    return (
        LifeDates(
            birth=birth,
            death=death,
            birth_circa=birth_circa,
            century=century,
            legendary=csv_life.legendary,
        ),
        conflicts,
    )
