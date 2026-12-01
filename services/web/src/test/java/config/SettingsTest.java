package config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.chattoexplore.config.Config;
import com.chattoexplore.config.ConfigException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettingsTest {

    @TempDir Path dir;
    Path conf;

    @BeforeEach
    void write() throws Exception {
        conf = dir.resolve("config.json");
        Files.writeString(conf, """
                {"web": {"db": {"host": "localhost", "port": 3306, "name": "chattoexplore", "user": "app_rw", "pool": {"maxSize": 10}},
                         "chatService": {"host": "localhost", "port": 8888}}}
                """);
    }

    @Test
    void dbSettingsFromConfigAndSecret() {
        DbSettings db = DbSettings.from(Config.load(conf, Map.of("DB_APP_RW_PASSWORD", "pw-123", "WEB_DB_HOST", "mysql")));
        assertEquals("jdbc:mysql://mysql:3306/chattoexplore?characterEncoding=UTF-8&connectionTimeZone=UTC", db.jdbcUrl());
        assertEquals("app_rw", db.user());
        assertEquals("pw-123", db.password());
        assertEquals(10, db.maxPoolSize());
        assertFalse(db.toString().contains("pw-123"), "password must not be printed");
    }

    @Test
    void missingDbPasswordNamesEnvFile() {
        ConfigException e = assertThrows(ConfigException.class, () -> DbSettings.from(Config.load(conf, Map.of())));
        assertEquals("Missing config: DB_APP_RW_PASSWORD (set it in secret-registry-service)", e.getMessage());
    }

    @Test
    void missingDbKeyNamesConfigJson() throws Exception {
        Files.writeString(conf, "{\"web\": {\"db\": {\"port\": 3306}}}");
        ConfigException e = assertThrows(ConfigException.class,
                () -> DbSettings.from(Config.load(conf, Map.of("DB_APP_RW_PASSWORD", "x"))));
        assertEquals("Missing config: web.db.host (set it in config.json)", e.getMessage());
    }

    @Test
    void chatServiceSettings() {
        ChatServiceSettings chat = ChatServiceSettings.from(Config.load(conf, Map.of("WEB_CHAT_SERVICE_PORT", "9999")));
        assertEquals(new ChatServiceSettings("localhost", 9999), chat);
    }
}
