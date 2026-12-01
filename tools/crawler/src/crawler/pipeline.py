"""Crawl pipeline: CSVs + WikiClient + overrides -> figures.json + crawl-report.md."""
from __future__ import annotations

import csv
import dataclasses
import datetime
import json
from pathlib import Path

from crawler.dates import estimate, merge_life, parse_life, parse_reign
from crawler.model import LifeDates, Record, RunResult, ValidationError, WikiClient

_MIN_YEAR = -3000
_SHORT_INFO_LIMIT = 200
_DETAIL_MD_LIMIT = 12000


def _clean(val: str | None) -> str | None:
    if val is None:
        return None
    s = val.strip()
    return s if s else None


def _truncate_sentence(text: str | None, limit: int = _SHORT_INFO_LIMIT) -> str | None:
    s = _clean(text)
    if s is None or len(s) <= limit:
        return s
    head = s[:limit]
    best = max(head.rfind(p) for p in (".", "!", "?", "…"))
    if best > 0:
        return head[: best + 1].rstrip()
    space = head.rfind(" ")
    if space > 0:
        return head[:space].rstrip()
    return head


def _stt_sort_key(source_key: str) -> tuple[int, int | str]:
    kind_prefix, _, stt = source_key.partition(":")
    kind_order = 0 if kind_prefix == "nguyen_thu" else 1
    return (kind_order, int(stt) if stt.isdigit() else stt)


def _read_csv(path: Path) -> list[dict[str, str]]:
    with path.open("r", encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def _load_overrides(path: Path | None) -> dict[str, dict]:
    if path is None:
        return {}
    data = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(data, dict):
        raise ValidationError(f"Overrides file must be a JSON object: {path}")
    return data


def _validate_records(
    records: list[Record],
    expected_rulers: int | None,
    current_year: int,
) -> None:
    ruler_count = 0
    for rec in records:
        if not rec.name or not rec.name.strip():
            raise ValidationError(f"{rec.source_key}: missing name")
        if rec.kind == "ruler":
            ruler_count += 1
            if rec.reign_start is None:
                raise ValidationError(f"{rec.source_key}: ruler missing reign_start")
        if (
            rec.birth_year is not None
            and rec.death_year is not None
            and rec.death_year < rec.birth_year
        ):
            raise ValidationError(
                f"{rec.source_key}: death_year ({rec.death_year}) < birth_year ({rec.birth_year})"
            )
        for field_name, year in (
            ("birth_year", rec.birth_year),
            ("death_year", rec.death_year),
            ("birth_year_estimated", rec.birth_year_estimated),
            ("reign_start", rec.reign_start),
            ("reign_end", rec.reign_end),
        ):
            if year is not None and not (_MIN_YEAR <= year <= current_year):
                raise ValidationError(
                    f"{rec.source_key}: {field_name}={year} out of range [{_MIN_YEAR}, {current_year}]"
                )

    if expected_rulers is not None and ruler_count != expected_rulers:
        raise ValidationError(
            f"Ruler count mismatch: got {ruler_count}, expected {expected_rulers}"
        )


def _collect_warnings(records: list[Record]) -> list[tuple[str, str]]:
    warnings: list[tuple[str, str]] = []
    for rec in records:
        if rec.kind == "ruler" and rec.reign_start is not None and rec.reign_end is not None:
            if rec.birth_year is not None and rec.reign_start < rec.birth_year:
                warnings.append(
                    (rec.source_key, f"reign_start ({rec.reign_start}) before birth_year ({rec.birth_year})")
                )
            if rec.death_year is not None and rec.reign_end > rec.death_year:
                warnings.append(
                    (rec.source_key, f"reign_end ({rec.reign_end}) after death_year ({rec.death_year})")
                )
        if not rec.image_url:
            warnings.append((rec.source_key, "missing image"))
        if not rec.short_info:
            warnings.append((rec.source_key, "missing short_info"))
    return warnings


def _format_report(result: RunResult) -> str:
    rulers = sum(1 for r in result.records if r.kind == "ruler")
    figures = sum(1 for r in result.records if r.kind == "figure")
    lines = [
        "# Crawl Report",
        "",
        "## Summary",
        f"- Rulers: {rulers}",
        f"- Figures: {figures}",
        f"- Total records: {len(result.records)}",
        f"- Unresolved: {len(result.unresolved)}",
        f"- Conflicts: {len(result.conflicts)}",
        f"- Warnings: {len(result.warnings)}",
        "",
        "## Unresolved",
    ]
    if result.unresolved:
        for key, reason in result.unresolved:
            lines.append(f"- `{key}`: {reason}")
    else:
        lines.append("- None")

    lines.extend(["", "## Conflicts"])
    if result.conflicts:
        for key, desc in result.conflicts:
            lines.append(f"- `{key}`: {desc}")
    else:
        lines.append("- None")

    lines.extend(["", "## Warnings"])
    if result.warnings:
        for key, desc in result.warnings:
            lines.append(f"- `{key}`: {desc}")
    else:
        lines.append("- None")

    return "\n".join(lines) + "\n"


def run(
    rulers_csv: Path | str,
    figures_csv: Path | str,
    client: WikiClient,
    out_dir: Path | str,
    overrides: Path | str | None = None,
    current_year: int | None = None,
    *,
    only: set[str] | None = None,
    dry_run: bool = False,
) -> RunResult:
    """Run the full crawl pipeline and write figures.json and crawl-report.md."""
    rulers_path = Path(rulers_csv)
    figures_path = Path(figures_csv)
    out_path = Path(out_dir)
    overrides_path = Path(overrides) if overrides is not None else None
    year_limit = current_year if current_year is not None else datetime.date.today().year

    ruler_rows = _read_csv(rulers_path)
    figure_rows = _read_csv(figures_path)
    override_map = _load_overrides(overrides_path)

    all_keys: set[str] = set()
    parsed_rows: list[tuple[str, str, dict[str, str]]] = []

    for prefix, kind, rows in (
        ("nguyen_thu", "ruler", ruler_rows),
        ("danh_nhan", "figure", figure_rows),
    ):
        for row in rows:
            stt = (row.get("STT") or "").strip()
            source_key = f"{prefix}:{stt}"
            if source_key in all_keys:
                raise ValidationError(f"Duplicate source_key: {source_key}")
            all_keys.add(source_key)
            parsed_rows.append((source_key, kind, row))

    for ov_key in override_map:
        if ov_key not in all_keys:
            raise ValidationError(f"Unknown override source_key: {ov_key}")

    if only is not None:
        unknown_only = sorted(only - all_keys)
        if unknown_only:
            raise ValidationError(f"Unknown source_key in --only: {', '.join(unknown_only)}")
        parsed_rows = [item for item in parsed_rows if item[0] in only]

    records: list[Record] = []
    unresolved: list[tuple[str, str]] = []
    conflicts: list[tuple[str, str]] = []

    for source_key, kind, row in parsed_rows:
        try:
            csv_life = parse_life(row.get("Sinh – mất") or "")
        except ValueError as exc:
            raise ValidationError(f"{source_key}: {exc}") from exc

        reign_start: int | None = None
        reign_end: int | None = None
        reign_text: str | None = None
        dynasty: str | None = None
        title: str | None = None
        birth_name: str | None = None
        period: str | None = None
        csv_short_info: str | None = None

        if kind == "ruler":
            dynasty = _clean(row.get("Triều đại / giai đoạn"))
            title = _clean(row.get("Chức danh"))
            name = _clean(row.get("Danh hiệu / miếu hiệu")) or ""
            birth_name = _clean(row.get("Tên húy / tên thật"))
            try:
                reign = parse_reign(row.get("Trị vì") or "")
            except ValueError as exc:
                raise ValidationError(f"{source_key}: {exc}") from exc
            reign_start, reign_end, reign_text = reign.start, reign.end, reign.text
            if (
                dynasty
                and "truyền thuyết" in dynasty.lower()
                and csv_life.birth is None
                and csv_life.death is None
                and csv_life.century is None
            ):
                csv_life = LifeDates(legendary=True)
        else:
            period = _clean(row.get("Thời kỳ"))
            name = _clean(row.get("Họ tên")) or ""
            csv_short_info = _truncate_sentence(row.get("Mô tả"), _SHORT_INFO_LIMIT)

        wiki_url = _clean(row.get("Wikipedia"))
        wiki_data = None
        is_unresolved = False
        unresolved_reason = ""
        if not wiki_url:
            is_unresolved = True
            unresolved_reason = "missing Wikipedia URL"
        else:
            wiki_data = client.fetch(wiki_url)
            if wiki_data is None:
                is_unresolved = True
                unresolved_reason = f"Wikipedia/Wikidata not found for {wiki_url}"

        if wiki_data is not None:
            merged_life, life_conflicts = merge_life(csv_life, wiki_data.birth, wiki_data.death)
            for desc in life_conflicts:
                conflicts.append((source_key, desc))
            short_info = (
                _truncate_sentence(wiki_data.summary, _SHORT_INFO_LIMIT)
                if kind == "ruler"
                else csv_short_info
            )
            detail_md = wiki_data.detail_md[:_DETAIL_MD_LIMIT] if wiki_data.detail_md else None
            other_names = "; ".join(wiki_data.aliases) if wiki_data.aliases else None
            hometown = _clean(wiki_data.hometown)
            wikidata_id = _clean(wiki_data.wikidata_id)
            img = wiki_data.image
        else:
            merged_life = csv_life
            short_info = csv_short_info if kind == "figure" else None
            detail_md = None
            other_names = None
            hometown = None
            wikidata_id = None
            img = None

        birth_est, precision = estimate(merged_life)

        rec = Record(
            source_key=source_key,
            kind=kind,  # type: ignore[arg-type]
            name=name,
            birth_name=birth_name,
            other_names=other_names,
            title=title,
            dynasty=dynasty,
            period=period,
            category=None,
            birth_year=merged_life.birth,
            death_year=merged_life.death,
            year_precision=precision,
            birth_year_estimated=birth_est,
            reign_start=reign_start,
            reign_end=reign_end,
            reign_text=reign_text,
            hometown=hometown,
            short_info=short_info,
            detail_md=detail_md,
            image_url=img.url if img else None,
            image_thumb_url=img.thumb_url if img else None,
            image_source_url=img.source_url if img else None,
            image_author=img.author if img else None,
            image_license=img.license if img else None,
            wiki_url=wiki_url,
            wikidata_id=wikidata_id,
        )

        ov = override_map.get(source_key)
        if ov is not None:
            for field_name, val in ov.items():
                if not hasattr(rec, field_name):
                    raise ValidationError(f"{source_key}: unknown override field {field_name!r}")
                setattr(rec, field_name, val)
            is_unresolved = False

        if is_unresolved:
            unresolved.append((source_key, unresolved_reason))
            if kind == "figure":
                continue

        records.append(rec)

    records.sort(key=lambda r: _stt_sort_key(r.source_key))
    unresolved.sort(key=lambda item: _stt_sort_key(item[0]))
    conflicts.sort(key=lambda item: _stt_sort_key(item[0]))

    expected_rulers = len(ruler_rows) if only is None else None
    _validate_records(records, expected_rulers, year_limit)
    warnings = _collect_warnings(records)

    result = RunResult(
        records=records,
        unresolved=unresolved,
        conflicts=conflicts,
        warnings=warnings,
    )

    if not dry_run and only is None:
        out_path.mkdir(parents=True, exist_ok=True)
        payload = [dataclasses.asdict(r) for r in records]
        (out_path / "figures.json").write_text(
            json.dumps(payload, ensure_ascii=False, indent=2) + "\n",
            encoding="utf-8",
        )
        (out_path / "crawl-report.md").write_text(
            _format_report(result),
            encoding="utf-8",
        )

    return result
