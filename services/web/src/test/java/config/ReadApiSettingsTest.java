package config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.chattoexplore.config.Config;
import com.chattoexplore.config.ConfigException;
import com.chattoexplore.web.figures.ApiSettings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReadApiSettingsTest {

    @TempDir Path dir;

    Config load(Map<String, String> env) throws Exception {
        Path conf = dir.resolve("config.json");
        Files.writeString(conf, """
                {"web": {"redis": {"host": "localhost", "port": 6379, "timeoutMillis": 500, "pool": {"maxSize": 16}}},
                 "timeline": {"chunkSize": 40, "maxChunkSize": 100, "searchMaxResults": 12, "searchMaxQueryChars": 60},
                 "cache": {"ttlSeconds": 3600, "versionTtlSeconds": 30}}
                """);
        return Config.load(conf, env);
    }

    @Test
    void redisSettingsWithSecretNeverPrinted() throws Exception {
        RedisSettings r = RedisSettings.from(load(Map.of("REDIS_PASSWORD", "redis-pw", "WEB_REDIS_HOST", "redis")));
        assertEquals(new RedisSettings("redis", 6379, 500, 16, "redis-pw"), r);
        assertFalse(r.toString().contains("redis-pw"));
    }

    @Test
    void missingRedisPasswordNamesEnvFile() {
        ConfigException e = assertThrows(ConfigException.class, () -> RedisSettings.from(load(Map.of())));
        assertEquals("Missing config: REDIS_PASSWORD (set it in secret-registry-service)", e.getMessage());
    }

    @Test
    void apiSettings() throws Exception {
        assertEquals(new ApiSettings(100, 3600, 30, 12, 60), ApiSettings.from(load(Map.of())));
    }
}
