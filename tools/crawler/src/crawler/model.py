"""Data model shared by the crawler modules (interface owned by the orchestrator — do not change).

Years are integers; negative numbers are BCE (258 TCN -> -258).
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Literal, Protocol

Precision = Literal["exact", "circa", "century", "estimated", "legendary", "unknown"]
Kind = Literal["ruler", "figure"]


class ValidationError(Exception):
    """Raised when the dataset breaks a fixed rule; the message names the offending source_key."""


@dataclass(frozen=True)
class LifeDates:
    """What a CSV 'Sinh – mất' cell says."""

    birth: int | None = None
    death: int | None = None
    birth_circa: bool = False
    century: int | None = None  # e.g. 15 for "thế kỷ XV", -3 for "thế kỷ III TCN"
    legendary: bool = False


@dataclass(frozen=True)
class Reign:
    start: int
    end: int
    text: str  # the original cell text, stripped


@dataclass(frozen=True)
class YearValue:
    """A year from Wikidata with its precision."""

    year: int
    precision: Literal["exact", "circa", "century"]


@dataclass(frozen=True)
class ImageInfo:
    url: str
    thumb_url: str
    source_url: str
    author: str | None
    license: str | None


@dataclass(frozen=True)
class WikiData:
    """Everything fetched for one Wikipedia URL (Wikipedia + Wikidata + Commons)."""

    title: str
    wikidata_id: str | None
    summary: str | None
    detail_md: str | None
    birth: YearValue | None = None
    death: YearValue | None = None
    hometown: str | None = None
    aliases: tuple[str, ...] = ()
    image: ImageInfo | None = None


class WikiClient(Protocol):
    def fetch(self, wiki_url: str) -> WikiData | None:
        """Return data for the page, or None when the page/item cannot be resolved."""
        ...


@dataclass
class Record:
    """One row of data/figures.json. Field names are the MySQL column names."""

    source_key: str
    kind: Kind
    name: str
    birth_name: str | None = None
    other_names: str | None = None
    title: str | None = None
    dynasty: str | None = None
    period: str | None = None
    category: str | None = None
    birth_year: int | None = None
    death_year: int | None = None
    year_precision: Precision = "unknown"
    birth_year_estimated: int | None = None
    reign_start: int | None = None
    reign_end: int | None = None
    reign_text: str | None = None
    hometown: str | None = None
    short_info: str | None = None
    detail_md: str | None = None
    image_url: str | None = None
    image_thumb_url: str | None = None
    image_source_url: str | None = None
    image_author: str | None = None
    image_license: str | None = None
    wiki_url: str | None = None
    wikidata_id: str | None = None


@dataclass
class RunResult:
    records: list[Record]
    unresolved: list[tuple[str, str]] = field(default_factory=list)  # (source_key, reason)
    conflicts: list[tuple[str, str]] = field(default_factory=list)  # (source_key, description)
    warnings: list[tuple[str, str]] = field(default_factory=list)  # (source_key, description)
