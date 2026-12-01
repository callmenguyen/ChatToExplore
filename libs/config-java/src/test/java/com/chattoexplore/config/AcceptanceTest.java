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
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Acceptance tests for the Java config loader (ADR 0013, Platform §3.1, PF-02/PF-03). */
class AcceptanceTest {

    static final String CONF = """
            {"web": {"port": 8080, "allowedOrigins": ["http://localhost:8080"], "sessionTimeoutMinutes": 30,
                     "db": {"host": "mysql", "pool": {"maxSize": 10}}},
             "protocol": {"maxPayloadBytes": 1048576, "maxBig": 5000000000},
             "cache": {"enabled": true, "ttlSeconds": 300},
             "chat": {"temperature": 0.2}}
            """;

    @TempDir Path dir;
    Path conf;

    @BeforeEach
    void write() throws Exception {
        conf = dir.resolve("config.json");
        Files.writeString(conf, CONF, StandardCharsets.UTF_8);
    }

    @ParameterizedTest
    @CsvSource({"web.port,WEB_PORT", "protocol.maxPayloadBytes,PROTOCOL_MAX_PAYLOAD_BYTES",
            "web.db.pool.maxSize,WEB_DB_POOL_MAX_SIZE", "web.allowedOrigins,WEB_ALLOWED_ORIGINS"})
    void envName(String key, String name) {
        assertEquals(name, Config.envName(key));
    }

    @Test
    void typedGettersReadConfigJson() {
        Config c = Config.load(conf, Map.of());
        assertEquals(8080, c.getInt("web.port"));
        assertEquals("mysql", c.getString("web.db.host"));
        assertEquals(10, c.getInt("web.db.pool.maxSize"));
        assertEquals(5_000_000_000L, c.getLong("protocol.maxBig"));
        assertTrue(c.getBool("cache.enabled"));
        assertEquals(List.of("http://localhost:8080"), c.getStringList("web.allowedOrigins"));
        assertEquals(0.2, c.getDouble("chat.temperature"));
    }

    @Test
    void envOverridesFile() {
        Config c = Config.load(conf, Map.of("WEB_PORT", "9090", "WEB_DB_HOST", "db.internal", "CACHE_ENABLED", "false",
                "WEB_ALLOWED_ORIGINS", "https://a.example, https://b.example", "CHAT_TEMPERATURE", "0.7"));
        assertEquals(9090, c.getInt("web.port"));
        assertEquals("db.internal", c.getString("web.db.host"));
        assertFalse(c.getBool("cache.enabled"));
        assertEquals(List.of("https://a.example", "https://b.example"), c.getStringList("web.allowedOrigins"));
        assertEquals(0.7, c.getDouble("chat.temperature"));
    }

    @Test
    void envOnlyKeyIsAccepted() {
        assertEquals(7001, Config.load(conf, Map.of("SEARCH_PORT", "7001")).getInt("search.port"));
    }

    @Test
    void pf02MissingKeyNamesKeyAndFile() {
        ConfigException e = assertThrows(ConfigException.class, () -> Config.load(conf, Map.of()).getString("web.db.name"));
        assertEquals("Missing config: web.db.name (set it in config.json)", e.getMessage());
        assertEquals("web.db.name", e.key());
        assertEquals("config.json", e.file());
    }

    @Test
    void pf03MissingSecretNamesEnvFile() {
        ConfigException e = assertThrows(ConfigException.class, () -> Config.load(conf, Map.of()).secret("DB_APP_RW_PASSWORD"));
        assertEquals("Missing config: DB_APP_RW_PASSWORD (set it in secret-registry-service)", e.getMessage());
    }

    @Test
    void secretReadsEnvOnlyAndRejectsBlank() {
        assertEquals("s3cret", Config.load(conf, Map.of("DB_APP_RW_PASSWORD", "s3cret")).secret("DB_APP_RW_PASSWORD"));
        assertThrows(ConfigException.class, () -> Config.load(conf, Map.of("DB_APP_RW_PASSWORD", " ")).secret("DB_APP_RW_PASSWORD"));
    }

    @Test
    void blankOrNullValueCountsAsMissing() throws Exception {
        Files.writeString(conf, "{\"web\": {\"host\": \"\", \"name\": null}}");
        Config c = Config.load(conf, Map.of());
        for (String key : List.of("web.host", "web.name")) {
            ConfigException e = assertThrows(ConfigException.class, () -> c.getString(key));
            assertTrue(e.getMessage().startsWith("Missing config: " + key), e.getMessage());
        }
    }

    @ParameterizedTest
    @CsvSource({"int,web.db.host", "bool,web.port", "int,cache.enabled", "list,web.port", "string,web.db", "int,protocol.maxBig"})
    void wrongTypeIsInvalid(String getter, String key) {
        Config c = Config.load(conf, Map.of());
        ConfigException e = assertThrows(ConfigException.class, () -> {
            switch (getter) {
                case "int" -> c.getInt(key);
                case "bool" -> c.getBool(key);
                case "list" -> c.getStringList(key);
                default -> c.getString(key);
            }
        });
        assertTrue(e.getMessage().startsWith("Invalid config: " + key + " (expected "), e.getMessage());
        assertTrue(e.getMessage().contains("config.json"), e.getMessage());
    }

    @Test
    void badEnvValueNamesEnvVariable() {
        Config c = Config.load(conf, Map.of("WEB_PORT", "eighty", "CACHE_ENABLED", "yes"));
        ConfigException e = assertThrows(ConfigException.class, () -> c.getInt("web.port"));
        assertTrue(e.getMessage().startsWith("Invalid config: web.port (expected int"), e.getMessage());
        assertTrue(e.getMessage().contains("WEB_PORT"), e.getMessage());
        assertThrows(ConfigException.class, () -> c.getBool("cache.enabled"));
    }

    @Test
    void missingConfigFile() {
        ConfigException e = assertThrows(ConfigException.class, () -> Config.load(dir.resolve("nope.json"), Map.of()));
        assertTrue(e.getMessage().startsWith("Missing config file:") && e.getMessage().contains("nope.json"), e.getMessage());
    }

    @Test
    void malformedConfigFile() throws Exception {
        Files.writeString(conf, "{not json");
        ConfigException e = assertThrows(ConfigException.class, () -> Config.load(conf, Map.of()));
        assertTrue(e.getMessage().startsWith("Invalid config file:"), e.getMessage());
    }

    @Test
    void orExitReturnsValue() {
        assertEquals(8080, Config.orExit(() -> Config.load(conf, Map.of()).getInt("web.port")));
    }

    @Test
    void orExitDoesNotHideOtherErrors() {
        assertThrows(ArithmeticException.class, () -> Config.orExit(() -> 1 / 0));
    }

    /** Started in a child JVM by {@link #orExitPrintsOneColoredLineAndExits1()}. */
    public static void main(String[] args) {
        Config.orExit(() -> Config.load(Path.of(args[0]), System.getenv()).getString("web.db.name"));
        System.out.println("unreachable");
    }

    @Test
    void orExitPrintsOneColoredLineAndExits1() throws Exception {
        String java = ProcessHandle.current().info().command().orElseThrow();
        Process p = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), AcceptanceTest.class.getName(), conf.toString())
                .redirectErrorStream(false).start();
        assertTrue(p.waitFor(60, TimeUnit.SECONDS));
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String err = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(1, p.exitValue(), err);
        assertEquals("", out);
        List<String> lines = err.strip().lines().toList();
        assertEquals(1, lines.size(), err);
        assertTrue(lines.get(0).contains("\u001b["), "colored");
        assertTrue(lines.get(0).contains("Missing config: web.db.name (set it in config.json)"), err);
        assertFalse(err.contains("Exception") || err.contains("\tat "), err);
    }
}
