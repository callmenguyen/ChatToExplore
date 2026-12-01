"""Config loader: config.json + environment, fail fast, no defaults (ADR 0013)."""

from __future__ import annotations

import json
import math
import os
import re
import sys
from collections.abc import Callable, Mapping
from pathlib import Path
from typing import Any, TypeVar

__all__ = ["CONFIG_FILE_VARIABLE", "Config", "ConfigError", "env_name", "or_exit"]

_T = TypeVar("_T")
CONFIG_FILE_VARIABLE = "CONFIG_FILE"
_INT32_MIN = -(2**31)
_INT32_MAX = 2**31 - 1
_INT_RE = re.compile(r"[+-]?\d+")
_CAMEL_ACRONYM_RE = re.compile(r"([A-Z]+)([A-Z][a-z])")
_CAMEL_BOUNDARY_RE = re.compile(r"([a-z0-9])([A-Z])")


class ConfigError(Exception):
    """Raised when configuration is missing, malformed, or has the wrong type."""

    def __init__(self, message: str, *, key: str = "", file: str = "") -> None:
        super().__init__(message)
        self.key = key
        self.file = file


def env_name(key: str) -> str:
    """Convert a dotted camelCase key to an UPPER_SNAKE_CASE environment variable name."""
    parts: list[str] = []
    for segment in key.split("."):
        s = _CAMEL_ACRONYM_RE.sub(r"\1_\2", segment)
        s = _CAMEL_BOUNDARY_RE.sub(r"\1_\2", s)
        parts.append(s.upper())
    return "_".join(parts)


def or_exit(fn: Callable[[], _T]) -> _T:
    """Run fn; on ConfigError print one red line to stderr and exit 1."""
    try:
        return fn()
    except ConfigError as exc:
        print(f"\x1b[31m{exc}\x1b[0m", file=sys.stderr)
        sys.exit(1)


class Config:
    """Typed, fail-fast configuration reader backed by config.json and environment."""

    def __init__(self, data: dict[str, Any], env: Mapping[str, str], file_name: str) -> None:
        self._data = data
        self._env = dict(env)
        self._file_name = file_name

    @classmethod
    def from_environment(cls, env: Mapping[str, str] | None = None) -> Config:
        """Load the file named by CONFIG_FILE; env (default os.environ) also supplies the overrides."""
        resolved_env = os.environ if env is None else env
        path = resolved_env.get(CONFIG_FILE_VARIABLE)
        if path is None or path.strip() == "":
            raise ConfigError(
                f"Missing config: {CONFIG_FILE_VARIABLE} (set it in the environment: path to config.json)",
                key=CONFIG_FILE_VARIABLE,
                file="environment",
            )
        return cls.load(path, resolved_env)

    @classmethod
    def load(cls, path: str | os.PathLike[str], env: Mapping[str, str] | None = None) -> Config:
        """Load JSON config from path and pair it with env (defaults to os.environ)."""
        p = Path(path)
        file_name = p.name
        if not p.exists():
            raise ConfigError(f"Missing config file: {p}", file=file_name)
        if p.is_dir():
            raise ConfigError(f"Invalid config file: {p} (path is a directory)", file=file_name)
        try:
            raw = p.read_text(encoding="utf-8")
            data = json.loads(raw)
        except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
            reason = str(exc).replace("\r", " ").replace("\n", " ")
            raise ConfigError(f"Invalid config file: {p} ({reason})", file=file_name) from exc
        if not isinstance(data, dict):
            raise ConfigError(f"Invalid config file: {p} (expected JSON object at root)", file=file_name)
        resolved_env = os.environ if env is None else env
        return cls(data, resolved_env, file_name)

    def _missing(self, key: str) -> ConfigError:
        return ConfigError(f"Missing config: {key} (set it in {self._file_name})", key=key, file=self._file_name)

    def _invalid(self, key: str, expected: str, from_env: bool, var_name: str) -> ConfigError:
        if from_env:
            msg = f"Invalid config: {key} (expected {expected}, set it in env {var_name})"
        else:
            msg = f"Invalid config: {key} (expected {expected}, set it in {self._file_name})"
        return ConfigError(msg, key=key, file=self._file_name)

    def _resolve(self, key: str) -> tuple[bool, Any, str]:
        var_name = env_name(key)
        if var_name in self._env:
            val = self._env[var_name]
            if val is None or val.strip() == "":
                raise self._missing(key)
            return True, val, var_name

        cur: Any = self._data
        for part in key.split("."):
            if not isinstance(cur, dict) or part not in cur:
                raise self._missing(key)
            cur = cur[part]

        if cur is None or (isinstance(cur, str) and cur.strip() == ""):
            raise self._missing(key)
        return False, cur, var_name

    def str(self, key: str) -> str:
        from_env, val, var_name = self._resolve(key)
        if from_env:
            return val
        if isinstance(val, str):
            return val
        raise self._invalid(key, "string", False, var_name)

    def int(self, key: str) -> int:
        from_env, val, var_name = self._resolve(key)
        if from_env:
            s = val.strip()
            if not _INT_RE.fullmatch(s):
                raise self._invalid(key, "int", True, var_name)
            n = int(s)
        else:
            if not isinstance(val, int) or isinstance(val, bool):
                raise self._invalid(key, "int", False, var_name)
            n = val
        if not (_INT32_MIN <= n <= _INT32_MAX):
            raise self._invalid(key, "int", from_env, var_name)
        return n

    def float(self, key: str) -> float:
        from_env, val, var_name = self._resolve(key)
        if from_env:
            try:
                f = float(val.strip())
            except ValueError:
                raise self._invalid(key, "float", True, var_name) from None
        else:
            if not isinstance(val, (int, float)) or isinstance(val, bool):
                raise self._invalid(key, "float", False, var_name)
            f = float(val)
        if not math.isfinite(f):
            raise self._invalid(key, "float", from_env, var_name)
        return f

    def bool(self, key: str) -> bool:
        from_env, val, var_name = self._resolve(key)
        if from_env:
            low = val.strip().lower()
            if low == "true":
                return True
            if low == "false":
                return False
            raise self._invalid(key, "bool", True, var_name)
        if isinstance(val, bool):
            return val
        raise self._invalid(key, "bool", False, var_name)

    def str_list(self, key: str) -> list[str]:
        from_env, val, var_name = self._resolve(key)
        if from_env:
            items = [item.strip() for item in val.split(",") if item.strip()]
            if not items:
                raise self._missing(key)
            return items
        if isinstance(val, list) and all(isinstance(x, str) for x in val):
            return list(val)
        raise self._invalid(key, "string list", False, var_name)

    def secret(self, name: str) -> str:
        """Read a secret from the environment only (secret-env puts it there from secret-registry-service, ADR 0018)."""
        val = self._env.get(name)
        if val is None or val.strip() == "":
            raise ConfigError(f"Missing config: {name} (set it in secret-registry-service)", key=name, file="secret-registry-service")
        return val
