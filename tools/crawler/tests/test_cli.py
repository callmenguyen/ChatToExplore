"""Unit tests for crawler.cli without live network access."""
import json
from pathlib import Path

import pytest

from crawler import cli
from crawler.model import WikiData

FIX = Path(__file__).parent / "fixtures"


class _StubClient:
    def __init__(self, settings, *, refresh: bool) -> None:
        self.settings = settings
        self.refresh = refresh

    def __enter__(self):
        return self

    def __exit__(self, *_: object) -> None:
        pass

    def fetch(self, wiki_url: str) -> WikiData | None:
        if "Kh%C3%B4ng_C%C3%B3_Trang" in wiki_url:
            return None
        return WikiData(
            title="Stub",
            wikidata_id="Q1",
            summary="Tóm tắt ngắn.",
            detail_md="Nội dung.",
        )


@pytest.fixture(autouse=True)
def config_file(tmp_path, monkeypatch):
    conf = tmp_path / "config.json"
    (tmp_path / "overrides.json").write_text("{}", encoding="utf-8")
    conf.write_text(json.dumps({"crawler": {
        "userAgent": "test-agent/1.0", "cacheDir": "cache", "requestIntervalSeconds": 0.0, "timeoutSeconds": 5.0,
        "maxRetries": 0, "rulersCsv": str(FIX / "rulers.csv"), "figuresCsv": str(FIX / "figures.csv"),
        "overridesFile": "overrides.json", "outDir": "data-out",
    }}), encoding="utf-8")
    monkeypatch.setenv("CONFIG_FILE", str(conf))
    return conf


def test_settings_resolve_relative_to_config_dir(tmp_path, config_file):
    from cte_config import Config

    wiki, paths = cli.load_settings(Config.load(config_file, env={}), config_file.parent)
    assert wiki.cache_dir == (tmp_path / "cache").resolve()
    assert wiki.user_agent == "test-agent/1.0" and wiki.max_retries == 0
    assert paths.overrides == (tmp_path / "overrides.json").resolve()
    assert paths.out == (tmp_path / "data-out").resolve()
    assert paths.rulers == (FIX / "rulers.csv").resolve()


def test_missing_crawler_key_exits_1_naming_it(tmp_path, monkeypatch, capsys):
    conf = tmp_path / "bad.json"
    conf.write_text(json.dumps({"crawler": {"cacheDir": "c"}}), encoding="utf-8")
    monkeypatch.setenv("CONFIG_FILE", str(conf))
    with pytest.raises(SystemExit) as e:
        cli.main(["--dry-run"])
    assert e.value.code == 1
    assert "Missing config: crawler.userAgent (set it in bad.json)" in capsys.readouterr().err


def test_cli_uses_configured_paths(tmp_path, monkeypatch, capsys):
    monkeypatch.setattr(cli, "HttpWikiClient", _StubClient)
    assert cli.main([]) == 0
    assert (tmp_path / "data-out" / "figures.json").exists()
    assert "Crawl complete:" in capsys.readouterr().out


def test_cli_only_prints_and_writes_nothing(tmp_path, monkeypatch, capsys):
    monkeypatch.setattr(cli, "HttpWikiClient", _StubClient)
    out = tmp_path / "out"
    code = cli.main([
        "--rulers", str(FIX / "rulers.csv"),
        "--figures", str(FIX / "figures.csv"),
        "--out", str(out),
        "--only", "nguyen_thu:4,danh_nhan:4",
    ])
    assert code == 0
    assert not out.exists()
    printed = json.loads(capsys.readouterr().out)
    assert [r["source_key"] for r in printed] == ["nguyen_thu:4", "danh_nhan:4"]


def test_cli_dry_run_writes_nothing(tmp_path, monkeypatch, capsys):
    monkeypatch.setattr(cli, "HttpWikiClient", _StubClient)
    out = tmp_path / "out"
    code = cli.main([
        "--rulers", str(FIX / "rulers.csv"),
        "--figures", str(FIX / "figures.csv"),
        "--out", str(out),
        "--dry-run",
    ])
    assert code == 0
    assert not out.exists()
    assert "Dry run:" in capsys.readouterr().out


def test_cli_validation_error_returns_nonzero(tmp_path, monkeypatch, capsys):
    monkeypatch.setattr(cli, "HttpWikiClient", _StubClient)
    out = tmp_path / "out"
    code = cli.main([
        "--rulers", str(FIX / "rulers_bad_dates.csv"),
        "--figures", str(FIX / "figures.csv"),
        "--out", str(out),
    ])
    assert code == 1
    assert not out.exists()
    assert "nguyen_thu:1" in capsys.readouterr().err
