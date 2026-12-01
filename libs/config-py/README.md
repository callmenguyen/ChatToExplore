# cte-config

Typed, fail-fast configuration loader for `config.json` + environment variables (no defaults).

## Usage

```python
from pathlib import Path
from cte_config import Config, ConfigError, env_name, or_exit

cfg = or_exit(lambda: Config.load(Path("config.json")))

port = or_exit(lambda: cfg.int("web.port"))          # overridden by WEB_PORT
host = or_exit(lambda: cfg.str("web.db.host"))       # overridden by WEB_DB_HOST
temp = or_exit(lambda: cfg.float("chat.temperature"))
enabled = or_exit(lambda: cfg.bool("cache.enabled"))
origins = or_exit(lambda: cfg.str_list("web.allowedOrigins"))
api_key = or_exit(lambda: cfg.secret("LLM_API_KEY")) # environment only

assert env_name("protocol.maxPayloadBytes") == "PROTOCOL_MAX_PAYLOAD_BYTES"
```

`or_exit(fn)` prints a single red line to `stderr` and exits with status `1` on `ConfigError`; all other exceptions propagate.
