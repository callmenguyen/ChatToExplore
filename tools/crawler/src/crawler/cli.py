"""CLI entry point for the ChatToExplore dataset crawler.

Settings come from config.json section `crawler` (found through CONFIG_FILE, ADR 0013). Relative paths are resolved
against the directory that holds config.json. --rulers/--figures/--overrides/--out override the configured paths.
"""
from __future__ import annotations

import argparse
import dataclasses
import json
import os
import sys
from pathlib import Path

from cte_config import CONFIG_FILE_VARIABLE, Config, or_exit

from crawler.model import ValidationError
from crawler.pipeline import run
from crawler.wiki import HttpWikiClient, WikiSettings


@dataclasses.dataclass(frozen=True)
class CrawlPaths:
    rulers: Path
    figures: Path
    overrides: Path
    out: Path


def load_settings(config: Config, base_dir: Path) -> tuple[WikiSettings, CrawlPaths]:
    def path(key: str) -> Path:
        return (base_dir / config.str(key)).resolve()

    wiki = WikiSettings(
        user_agent=config.str("crawler.userAgent"),
        cache_dir=path("crawler.cacheDir"),
        min_interval=config.float("crawler.requestIntervalSeconds"),
        timeout=config.float("crawler.timeoutSeconds"),
        max_retries=config.int("crawler.maxRetries"),
    )
    paths = CrawlPaths(
        rulers=path("crawler.rulersCsv"),
        figures=path("crawler.figuresCsv"),
        overrides=path("crawler.overridesFile"),
        out=path("crawler.outDir"),
    )
    return wiki, paths


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="crawl",
        description="Crawl Wikipedia, Wikidata and Commons to build figures.json and crawl-report.md. "
        "Paths and HTTP settings come from config.json (crawler.*); the options below override the paths.",
    )
    parser.add_argument("--rulers", type=Path, help="rulers CSV (overrides crawler.rulersCsv)")
    parser.add_argument("--figures", type=Path, help="figures CSV (overrides crawler.figuresCsv)")
    parser.add_argument("--overrides", type=Path, help="overrides JSON (overrides crawler.overridesFile)")
    parser.add_argument("--out", type=Path, help="output directory (overrides crawler.outDir)")
    parser.add_argument("--only", type=str, help="comma-separated source keys to crawl and print; writes nothing")
    parser.add_argument("--dry-run", action="store_true", help="run the full pipeline and print the summary; writes nothing")
    parser.add_argument("--refresh", action="store_true", help="bypass the on-disk HTTP cache and re-fetch")
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = _build_parser()
    args = parser.parse_args(argv)

    config = or_exit(Config.from_environment)
    base_dir = Path(os.environ[CONFIG_FILE_VARIABLE]).resolve().parent
    wiki_settings, paths = or_exit(lambda: load_settings(config, base_dir))

    only_keys: set[str] | None = None
    if args.only is not None:
        only_keys = {k.strip() for k in args.only.split(",") if k.strip()}
        if not only_keys:
            parser.error("--only requires at least one source key")

    try:
        with HttpWikiClient(wiki_settings, refresh=args.refresh) as client:
            result = run(
                rulers_csv=args.rulers or paths.rulers,
                figures_csv=args.figures or paths.figures,
                client=client,
                out_dir=args.out or paths.out,
                overrides=args.overrides or paths.overrides,
                only=only_keys,
                dry_run=args.dry_run,
            )
    except ValidationError as exc:
        print(f"Validation error: {exc}", file=sys.stderr)
        return 1

    if only_keys is not None:
        payload = [dataclasses.asdict(r) for r in result.records]
        print(json.dumps(payload, ensure_ascii=False, indent=2))
    else:
        rulers = sum(1 for r in result.records if r.kind == "ruler")
        figures = sum(1 for r in result.records if r.kind == "figure")
        mode = "Dry run" if args.dry_run else "Crawl complete"
        print(
            f"{mode}: {rulers} rulers, {figures} figures, "
            f"{len(result.unresolved)} unresolved, "
            f"{len(result.conflicts)} conflicts, "
            f"{len(result.warnings)} warnings."
        )

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
