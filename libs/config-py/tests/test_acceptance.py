"""Acceptance tests for the Python config loader (ADR 0013, Platform §3.1, PF-02/PF-03)."""
import json
import subprocess
import sys
import textwrap

import pytest

from cte_config import Config, ConfigError, env_name, or_exit

CONF = {
    "web": {"port": 8080, "allowedOrigins": ["http://localhost:8080"], "db": {"host": "mysql", "pool": {"maxSize": 10}}},
    "protocol": {"maxPayloadBytes": 1048576},
    "cache": {"enabled": True, "ttlSeconds": 300},
    "chat": {"model": "qwen3:8b", "temperature": 0.2},
}


@pytest.fixture
def conf_path(tmp_path):
    p = tmp_path / "config.json"
    p.write_text(json.dumps(CONF), encoding="utf-8")
    return p


@pytest.mark.parametrize(
    "key, name",
    [
        ("web.port", "WEB_PORT"),
        ("protocol.maxPayloadBytes", "PROTOCOL_MAX_PAYLOAD_BYTES"),
        ("web.db.pool.maxSize", "WEB_DB_POOL_MAX_SIZE"),
        ("web.allowedOrigins", "WEB_ALLOWED_ORIGINS"),
    ],
)
def test_env_name(key, name):
    assert env_name(key) == name


def test_typed_getters_read_config_json(conf_path):
    cfg = Config.load(conf_path, env={})
    assert cfg.int("web.port") == 8080
    assert cfg.str("web.db.host") == "mysql"
    assert cfg.int("web.db.pool.maxSize") == 10
    assert cfg.bool("cache.enabled") is True
    assert cfg.str_list("web.allowedOrigins") == ["http://localhost:8080"]
    assert cfg.float("chat.temperature") == 0.2


def test_env_overrides_file(conf_path):
    cfg = Config.load(conf_path, env={
        "WEB_PORT": "9090", "WEB_DB_HOST": "db.internal", "CACHE_ENABLED": "false",
        "WEB_ALLOWED_ORIGINS": "https://a.example, https://b.example", "CHAT_TEMPERATURE": "0.7",
    })
    assert cfg.int("web.port") == 9090
    assert cfg.str("web.db.host") == "db.internal"
    assert cfg.bool("cache.enabled") is False
    assert cfg.str_list("web.allowedOrigins") == ["https://a.example", "https://b.example"]
    assert cfg.float("chat.temperature") == 0.7


def test_env_only_key_is_accepted(conf_path):
    cfg = Config.load(conf_path, env={"SEARCH_PORT": "7001"})
    assert cfg.int("search.port") == 7001


def test_pf02_missing_key_names_key_and_file(conf_path):
    cfg = Config.load(conf_path, env={})
    with pytest.raises(ConfigError) as e:
        cfg.str("web.db.name")
    assert str(e.value) == "Missing config: web.db.name (set it in config.json)"
    assert e.value.key == "web.db.name" and e.value.file == "config.json"


def test_pf03_missing_secret_names_env_file(conf_path):
    cfg = Config.load(conf_path, env={})
    with pytest.raises(ConfigError) as e:
        cfg.secret("LLM_API_KEY")
    assert str(e.value) == "Missing config: LLM_API_KEY (set it in secret-registry-service)"


def test_secret_reads_env_only_and_rejects_blank(conf_path):
    assert Config.load(conf_path, env={"LLM_API_KEY": "k-123"}).secret("LLM_API_KEY") == "k-123"
    with pytest.raises(ConfigError):
        Config.load(conf_path, env={"LLM_API_KEY": "   "}).secret("LLM_API_KEY")


def test_blank_or_null_value_counts_as_missing(tmp_path):
    p = tmp_path / "config.json"
    p.write_text(json.dumps({"web": {"host": "", "name": None}}), encoding="utf-8")
    cfg = Config.load(p, env={})
    for key in ("web.host", "web.name"):
        with pytest.raises(ConfigError, match=f"Missing config: {key}"):
            cfg.str(key)


@pytest.mark.parametrize(
    "getter, key",
    [("int", "web.db.host"), ("bool", "web.port"), ("int", "cache.enabled"), ("str_list", "web.port"), ("str", "web.db")],
)
def test_wrong_type_is_invalid(conf_path, getter, key):
    cfg = Config.load(conf_path, env={})
    with pytest.raises(ConfigError) as e:
        getattr(cfg, getter)(key)
    assert str(e.value).startswith(f"Invalid config: {key} (expected ")
    assert "config.json" in str(e.value)


def test_bad_env_value_names_env_variable(conf_path):
    cfg = Config.load(conf_path, env={"WEB_PORT": "eighty", "CACHE_ENABLED": "yes"})
    with pytest.raises(ConfigError) as e:
        cfg.int("web.port")
    assert str(e.value).startswith("Invalid config: web.port (expected int") and "WEB_PORT" in str(e.value)
    with pytest.raises(ConfigError):
        cfg.bool("cache.enabled")  # only "true"/"false"


def test_missing_config_file(tmp_path):
    with pytest.raises(ConfigError) as e:
        Config.load(tmp_path / "nope.json", env={})
    assert str(e.value).startswith("Missing config file:") and "nope.json" in str(e.value)


def test_malformed_config_file(tmp_path):
    p = tmp_path / "config.json"
    p.write_text("{not json", encoding="utf-8")
    with pytest.raises(ConfigError) as e:
        Config.load(p, env={})
    assert str(e.value).startswith("Invalid config file:")


def test_load_uses_os_environ_by_default(conf_path, monkeypatch):
    monkeypatch.setenv("WEB_PORT", "1234")
    assert Config.load(conf_path).int("web.port") == 1234


def test_or_exit_returns_value(conf_path):
    assert or_exit(lambda: Config.load(conf_path, env={}).int("web.port")) == 8080


def test_or_exit_prints_one_colored_line_and_exits_1(conf_path):
    script = textwrap.dedent(f"""
        from cte_config import Config, or_exit
        or_exit(lambda: Config.load({str(conf_path)!r}, env={{}}).str("web.db.name"))
        print("unreachable")
    """)
    proc = subprocess.run([sys.executable, "-c", script], capture_output=True, text=True, timeout=30)
    assert proc.returncode == 1
    assert proc.stdout == ""
    lines = proc.stderr.strip("\n").splitlines()
    assert len(lines) == 1, proc.stderr
    assert "\x1b[" in lines[0]  # ANSI color
    assert "Missing config: web.db.name (set it in config.json)" in lines[0]
    assert "Traceback" not in proc.stderr


def test_or_exit_does_not_hide_other_errors():
    with pytest.raises(ZeroDivisionError):
        or_exit(lambda: 1 / 0)
