import pytest

from cte_config import Config, ConfigError


def test_reads_path_from_config_file_variable(tmp_path):
    conf = tmp_path / "config.json"
    conf.write_text('{"web": {"port": 8080}}', encoding="utf-8")
    assert Config.from_environment({"CONFIG_FILE": str(conf), "WEB_PORT": "9000"}).int("web.port") == 9000


@pytest.mark.parametrize("env", [{}, {"CONFIG_FILE": "  "}])
def test_missing_config_file_variable(env):
    with pytest.raises(ConfigError) as e:
        Config.from_environment(env)
    assert str(e.value) == "Missing config: CONFIG_FILE (set it in the environment: path to config.json)"
    assert e.value.key == "CONFIG_FILE"


def test_uses_os_environ_by_default(tmp_path, monkeypatch):
    conf = tmp_path / "config.json"
    conf.write_text('{"a": {"b": "x"}}', encoding="utf-8")
    monkeypatch.setenv("CONFIG_FILE", str(conf))
    assert Config.from_environment().str("a.b") == "x"
