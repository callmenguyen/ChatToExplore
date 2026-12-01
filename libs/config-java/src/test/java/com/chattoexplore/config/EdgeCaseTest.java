package com.chattoexplore.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Additional edge-case unit tests for {@link Config}. */
class EdgeCaseTest {

    @TempDir Path dir;

    @Test
    void nonObjectRootIsInvalidFile() throws Exception {
        Path conf = dir.resolve("config.json");
        Files.writeString(conf, "[1, 2, 3]", StandardCharsets.UTF_8);
        ConfigException e = assertThrows(ConfigException.class, () -> Config.load(conf, Map.of()));
        assertTrue(e.getMessage().startsWith("Invalid config file:"), e.getMessage());
    }

    @Test
    void intAndLongBoundsAndEnvParsing() throws Exception {
        Path conf = dir.resolve("config.json");
        Files.writeString(conf, """
                {"i": {"min": -2147483648, "max": 2147483647, "tooLow": -2147483649},
                 "l": {"big": 9000000000, "flt": 1.5}}
                """, StandardCharsets.UTF_8);
        Config c = Config.load(conf, Map.of("ENV_INT_BAD", "2147483648", "ENV_LONG_OK", "9000000000", "ENV_LONG_BAD", "nope"));

        assertEquals(-2147483648, c.getInt("i.min"));
        assertEquals(2147483647, c.getInt("i.max"));
        assertEquals(9_000_000_000L, c.getLong("l.big"));
        assertEquals(9_000_000_000L, c.getLong("env.longOk"));

        assertThrows(ConfigException.class, () -> c.getInt("i.tooLow"));
        assertThrows(ConfigException.class, () -> c.getInt("env.intBad"));
        assertThrows(ConfigException.class, () -> c.getLong("l.flt"));
        assertThrows(ConfigException.class, () -> c.getLong("env.longBad"));
    }

    @Test
    void doubleRejectsNonFiniteAndBadEnv() throws Exception {
        Path conf = dir.resolve("config.json");
        Files.writeString(conf, "{\"ok\": 2, \"bad\": true}", StandardCharsets.UTF_8);
        Config c = Config.load(conf, Map.of("ENV_NAN", "NaN", "ENV_INF", "Infinity", "ENV_BAD", "xyz"));

        assertEquals(2.0, c.getDouble("ok"));
        for (String key : List.of("bad", "env.nan", "env.inf", "env.bad")) {
            ConfigException e = assertThrows(ConfigException.class, () -> c.getDouble(key));
            assertTrue(e.getMessage().startsWith("Invalid config: " + key + " (expected double"), e.getMessage());
        }
    }

    @Test
    void boolEnvIsCaseInsensitive() throws Exception {
        Path conf = dir.resolve("config.json");
        Files.writeString(conf, "{}", StandardCharsets.UTF_8);
        Config c = Config.load(conf, Map.of("A_FLAG", "TRUE", "B_FLAG", " False "));
        assertTrue(c.getBool("a.flag"));
        assertFalse(c.getBool("b.flag"));
    }

    @Test
    void stringListRejectsNonStringElementsAndBlankEnv() throws Exception {
        Path conf = dir.resolve("config.json");
        Files.writeString(conf, "{\"items\": [\"ok\", 42]}", StandardCharsets.UTF_8);
        Config c = Config.load(conf, Map.of("COMMA_ONLY", " , , "));
        assertThrows(ConfigException.class, () -> c.getStringList("items"));
        assertThrows(ConfigException.class, () -> c.getStringList("comma.only"));
    }

    @Test
    void blankEnvOverrideDoesNotFallBackToFile() throws Exception {
        Path conf = dir.resolve("config.json");
        Files.writeString(conf, "{\"web\": {\"host\": \"localhost\"}}", StandardCharsets.UTF_8);
        Config c = Config.load(conf, Map.of("WEB_HOST", "   "));
        ConfigException e = assertThrows(ConfigException.class, () -> c.getString("web.host"));
        assertTrue(e.getMessage().startsWith("Missing config: web.host"), e.getMessage());
    }

    @Test
    void intermediateNonObjectIsMissing() throws Exception {
        Path conf = dir.resolve("config.json");
        Files.writeString(conf, "{\"web\": \"scalar\"}", StandardCharsets.UTF_8);
        Config c = Config.load(conf, Map.of());
        ConfigException e = assertThrows(ConfigException.class, () -> c.getString("web.host"));
        assertTrue(e.getMessage().startsWith("Missing config: web.host"), e.getMessage());
    }

    @Test
    void envNameAcronyms() {
        assertEquals("LLM_API_URL", Config.envName("llm.apiURL"));
        assertEquals("WEB_V2_ENDPOINT", Config.envName("web.v2Endpoint"));
    }
}
