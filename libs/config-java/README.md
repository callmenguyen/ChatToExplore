# config-java

Typed, fail-fast configuration loader for `config.json` + environment variables (no defaults).

## Usage

```java
import com.chattoexplore.config.Config;
import java.nio.file.Path;
import java.util.List;

Config cfg = Config.orExit(() -> Config.load(Path.of("config.json"), System.getenv()));

int port = Config.orExit(() -> cfg.getInt("web.port"));          // overridden by WEB_PORT
String host = Config.orExit(() -> cfg.getString("web.db.host")); // overridden by WEB_DB_HOST
long maxBig = Config.orExit(() -> cfg.getLong("protocol.maxBig"));
double temp = Config.orExit(() -> cfg.getDouble("chat.temperature"));
boolean enabled = Config.orExit(() -> cfg.getBool("cache.enabled"));
List<String> origins = Config.orExit(() -> cfg.getStringList("web.allowedOrigins"));
String password = Config.orExit(() -> cfg.secret("DB_APP_RW_PASSWORD")); // environment only

String var = Config.envName("protocol.maxPayloadBytes"); // "PROTOCOL_MAX_PAYLOAD_BYTES"
```

`Config.orExit(supplier)` prints a single red line to `stderr` and exits with status `1` on `ConfigException`; all other exceptions propagate.
