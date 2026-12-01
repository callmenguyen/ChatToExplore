"""Additional edge-case unit tests for cte_config."""

import json

import pytest

from cte_config import Config, ConfigError, env_name


def test_non_object_root_is_invalid_file(tmp_path):
    p = tmp_path / "config.json"
    p.write_text("[1, 2, 3]", encoding="utf-8")
    with pytest.raises(ConfigError) as exc:
        Config.load(p, env={})
    assert str(exc.value).startswith("Invalid config file:")


def test_int_32bit_bounds_file_and_env(tmp_path):
    p = tmp_path / "config.json"
    p.write_text(
        json.dumps({"ok": {"min": -2147483648, "max": 2147483647}, "bad": {"low": -2147483649, "high": 2147483648}}),
        encoding="utf-8",
    )
    cfg = Config.load(p, env={"ENV_BAD": "2147483648", "ENV_OK": "-2147483648"})
    assert cfg.int("ok.min") == -2147483648
    assert cfg.int("ok.max") == 2147483647
    assert cfg.int("env.ok") == -2147483648
    for key in ("bad.low", "bad.high", "env.bad"):
        with pytest.raises(ConfigError, match=f"Invalid config: {key} \\(expected int"):
            cfg.int(key)


def test_float_rejects_non_finite_and_bad_types(tmp_path):
    p = tmp_path / "config.json"
    p.write_text(json.dumps({"a": True, "b": "1.5", "c": 2}), encoding="utf-8")
    cfg = Config.load(p, env={"NAN_VAL": "nan", "INF_VAL": "inf", "BAD_VAL": "abc"})
    assert cfg.float("c") == 2.0
    for key in ("a", "b", "nan.val", "inf.val", "bad.val"):
        with pytest.raises(ConfigError, match=f"Invalid config: {key} \\(expected float"):
            cfg.float(key)


def test_bool_env_is_case_insensitive(tmp_path):
    p = tmp_path / "config.json"
    p.write_text("{}", encoding="utf-8")
    cfg = Config.load(p, env={"A_FLAG": "TRUE", "B_FLAG": " False "})
    assert cfg.bool("a.flag") is True
    assert cfg.bool("b.flag") is False


def test_str_list_rejects_non_string_elements_and_blank_env(tmp_path):
    p = tmp_path / "config.json"
    p.write_text(json.dumps({"items": ["ok", 42]}), encoding="utf-8")
    cfg = Config.load(p, env={"COMMA_ONLY": " , , "})
    with pytest.raises(ConfigError, match="Invalid config: items"):
        cfg.str_list("items")
    with pytest.raises(ConfigError, match="Missing config: comma.only"):
        cfg.str_list("comma.only")


def test_blank_env_override_does_not_fall_back_to_file(tmp_path):
    p = tmp_path / "config.json"
    p.write_text(json.dumps({"web": {"host": "localhost"}}), encoding="utf-8")
    cfg = Config.load(p, env={"WEB_HOST": "   "})
    with pytest.raises(ConfigError, match="Missing config: web.host"):
        cfg.str("web.host")


def test_intermediate_non_object_is_missing(tmp_path):
    p = tmp_path / "config.json"
    p.write_text(json.dumps({"web": "not-an-object"}), encoding="utf-8")
    cfg = Config.load(p, env={})
    with pytest.raises(ConfigError, match="Missing config: web.host"):
        cfg.str("web.host")


def test_env_name_acronyms():
    assert env_name("llm.apiURL") == "LLM_API_URL"
    assert env_name("web.v2Endpoint") == "WEB_V2_ENDPOINT"
