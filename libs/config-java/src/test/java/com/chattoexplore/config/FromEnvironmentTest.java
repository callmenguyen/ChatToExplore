package com.chattoexplore.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FromEnvironmentTest {

    @TempDir Path dir;

    @Test
    void readsPathFromConfigFileVariableAndKeepsEnvOverrides() throws Exception {
        Path conf = dir.resolve("config.json");
        Files.writeString(conf, "{\"web\": {\"port\": 8080}}");
        Config c = Config.fromEnvironment(Map.of("CONFIG_FILE", conf.toString(), "WEB_PORT", "9000"));
        assertEquals(9000, c.getInt("web.port"));
    }

    @Test
    void missingConfigFileVariableNamesIt() {
        ConfigException e = assertThrows(ConfigException.class, () -> Config.fromEnvironment(Map.of()));
        assertEquals("Missing config: CONFIG_FILE (set it in the environment: path to config.json)", e.getMessage());
        assertEquals("CONFIG_FILE", e.key());
    }

    @Test
    void blankConfigFileVariableIsMissing() {
        assertThrows(ConfigException.class, () -> Config.fromEnvironment(Map.of("CONFIG_FILE", " ")));
    }
}
