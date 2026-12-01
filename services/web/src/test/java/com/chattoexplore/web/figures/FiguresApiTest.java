package com.chattoexplore.web.figures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;

/** Read API against real MySQL 8.4 + Redis 7 (Timeline §5, FigureDetail §5, Platform §3.2, ADR 0008). */
@Testcontainers
class FiguresApiTest {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withCommand("--innodb-ft-min-token-size=1");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7").withExposedPorts(6379);

    static final ObjectMapper JSON = new ObjectMapper();
    static HikariDataSource dataSource;
    static JedisPool jedis;

    final MutableClock clock = new MutableClock();
    FiguresApi api;

    @BeforeAll
    static void setUp() {
        Flyway.configure().dataSource(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword()).defaultSchema(MYSQL.getDatabaseName())
                .locations("filesystem:../../db/migrations")
                .placeholders(Map.of("app_rw_password", "app-pw", "chat_ro_password", "ro-pw")).load().migrate();
        HikariConfig hc = new HikariConfig();
        hc.setJdbcUrl(MYSQL.getJdbcUrl());
        hc.setUsername("app_rw");
        hc.setPassword("app-pw");
        hc.setMaximumPoolSize(4);
        dataSource = new HikariDataSource(hc);
        jedis = new JedisPool(new JedisPoolConfig(), REDIS.getHost(), REDIS.getMappedPort(6379), 2000);
    }

    @AfterAll
    static void tearDown() {
        jedis.close();
        dataSource.close();
    }

    static void sql(String... statements) throws Exception {
        try (Connection c = DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword()); Statement s = c.createStatement()) {
            for (String st : statements) s.executeUpdate(st);
        }
    }

    @BeforeEach
    void data() throws Exception {
        sql("DELETE FROM figures", "DELETE FROM dataset_meta",
                "INSERT INTO dataset_meta (id, version, sha256) VALUES (1, 1, REPEAT('a', 64))",
                // same anchor year 1225: ruler must come before the figure even with a higher id
                "INSERT INTO figures (id, source_key, kind, name, year_precision, birth_year_estimated, short_info) VALUES (10, 'danh_nhan:10', 'figure', 'Người A', 'estimated', 1225, 'A')",
                "INSERT INTO figures (id, source_key, kind, name, title, year_precision, reign_start, reign_end, reign_text, birth_year, death_year, birth_year_estimated, image_thumb_url, detail_md, hometown, wiki_url)"
                        + " VALUES (20, 'nguyen_thu:56', 'ruler', 'Trần Thái Tông', 'Vua', 'exact', 1225, 1258, '1225–1258', 1218, 1277, 1218, 'https://upload.wikimedia.org/t.jpg', '## Thân thế', 'Thái Bình', 'https://vi.wikipedia.org/wiki/T')",
                "INSERT INTO figures (id, source_key, kind, name, year_precision, reign_start, reign_end, reign_text) VALUES (1, 'nguyen_thu:1', 'ruler', 'Hùng Quốc Vương', 'legendary', -2524, -2253, '2524–2253 TCN')",
                "INSERT INTO figures (id, source_key, kind, name, year_precision, birth_year_estimated) VALUES (30, 'danh_nhan:30', 'figure', 'Người B', 'exact', 1300)",
                "INSERT INTO figures (id, source_key, kind, name, year_precision) VALUES (40, 'danh_nhan:40', 'figure', 'Âu Cơ', 'legendary')",
                "INSERT INTO figures (id, source_key, kind, name, year_precision) VALUES (41, 'danh_nhan:41', 'figure', 'Bà Chúa Kho', 'unknown')");
        try (var j = jedis.getResource()) {
            j.flushAll();
        }
        api = new FiguresApi(new FigureRepository(dataSource), new RedisFigureCache(jedis), new ApiSettings(3, 300, 60, 3, 20), clock);
    }

    JsonNode ok(String path, Map<String, String> query) throws Exception {
        ApiResponse r = api.handle(path, query);
        assertEquals(200, r.status(), r.json());
        return JSON.readTree(r.json());
    }

    static List<Long> ids(JsonNode items) {
        List<Long> out = new ArrayList<>();
        items.forEach(n -> out.add(n.get("id").asLong()));
        return out;
    }

    @Test
    void datasetVersion() throws Exception {
        assertEquals(1, ok("/dataset-version", Map.of()).get("version").asInt());
    }

    @Test
    void chunksFollowKeysetOrderAndEndWithNullNext() throws Exception {
        JsonNode first = ok("/figures", Map.of("limit", "2"));
        assertEquals(List.of(1L, 20L), ids(first.get("items")));
        assertEquals("1225:20", first.get("next").asText());
        JsonNode second = ok("/figures", Map.of("limit", "2", "after", "1225:20"));
        assertEquals(List.of(10L, 30L), ids(second.get("items")));
        assertTrue(second.get("next").isNull(), "no more rows after the last chunk");
        JsonNode all = ok("/figures", Map.of("limit", "3"));
        assertEquals(List.of(1L, 20L, 10L), ids(all.get("items")));
        JsonNode rest = ok("/figures", Map.of("limit", "3", "after", all.get("next").asText()));
        assertEquals(List.of(30L), ids(rest.get("items")));
        assertTrue(rest.get("next").isNull());
    }

    @Test
    void cardDtoFields() throws Exception {
        JsonNode items = ok("/figures", Map.of("limit", "2")).get("items");
        JsonNode hung = items.get(0);
        assertEquals("ruler", hung.get("kind").asText());
        assertTrue(hung.get("legendary").asBoolean());
        assertEquals(-2524, hung.get("anchorYear").asInt());
        assertEquals("2524–2253 TCN", hung.get("reignText").asText());
        assertTrue(hung.get("birthYear").isNull());
        JsonNode ttt = items.get(1);
        assertEquals("Trần Thái Tông", ttt.get("name").asText());
        assertEquals("Vua", ttt.get("title").asText());
        assertEquals("https://upload.wikimedia.org/t.jpg", ttt.get("imageThumbUrl").asText());
        assertEquals(1218, ttt.get("birthYear").asInt());
        assertEquals(1277, ttt.get("deathYear").asInt());
        assertEquals("exact", ttt.get("yearPrecision").asText());
        assertFalse(ttt.get("legendary").asBoolean());
        assertFalse(ttt.has("detailMd"), "card must not carry the detail");
        for (String f : List.of("id", "kind", "name", "title", "imageThumbUrl", "birthYear", "deathYear", "yearPrecision",
                "reignStart", "reignEnd", "reignText", "anchorYear", "shortInfo", "legendary")) {
            assertTrue(ttt.has(f), f);
        }
    }

    @Test
    void unknownListHasOnlyNullAnchorsSortedByName() throws Exception {
        JsonNode items = ok("/figures/unknown", Map.of()).get("items");
        assertEquals(List.of(40L, 41L), ids(items)); // "Âu Cơ" < "Bà Chúa Kho" in utf8mb4_0900_ai_ci
        assertTrue(items.get(0).get("anchorYear").isNull());
    }

    @Test
    void detailEndpoint() throws Exception {
        JsonNode d = ok("/figures/20", Map.of());
        assertEquals("Trần Thái Tông", d.get("name").asText());
        assertEquals("## Thân thế", d.get("detailMd").asText());
        assertEquals("Thái Bình", d.get("hometown").asText());
        assertEquals(1218, d.get("birthYearEstimated").asInt());
        assertEquals("https://vi.wikipedia.org/wiki/T", d.get("wikiUrl").asText());
        for (String f : List.of("birthName", "otherNames", "dynasty", "period", "category", "imageUrl", "imageAuthor",
                "imageLicense", "imageSourceUrl", "wikidataId", "shortInfo", "legendary")) {
            assertTrue(d.has(f), f);
        }
    }

    @Test
    void fd09UnknownIdIs404AndNonNumericIs400() {
        assertEquals(404, api.handle("/figures/999999", Map.of()).status());
        assertEquals(400, api.handle("/figures/abc", Map.of()).status());
        assertEquals(400, api.handle("/figures/-1", Map.of()).status());
        assertEquals(404, api.handle("/nope", Map.of()).status());
    }

    @Test
    void tl11BadLimitOrCursorIs400WithNoData() throws Exception {
        for (Map<String, String> q : List.<Map<String, String>>of(Map.of("limit", "4"), Map.of("limit", "0"), Map.of("limit", "-1"), Map.of("limit", "x"),
                Map.of(), Map.of("limit", "2", "after", "garbage"), Map.of("limit", "2", "after", "1225:999999"))) {
            ApiResponse r = api.handle("/figures", q);
            assertEquals(400, r.status(), q.toString());
            JsonNode body = JSON.readTree(r.json());
            assertEquals("bad_request", body.get("error").asText());
            assertFalse(body.has("items"));
        }
    }

    /** Extra rows for search only, so the chunk tests keep their fixed timeline. */
    static void searchRows() throws Exception {
        sql(
                "INSERT INTO figures (id, source_key, kind, name, birth_name, other_names, year_precision, reign_start, reign_end, reign_text) VALUES (72, 'nguyen_thu:72', 'ruler', 'Lê Thái Tổ', 'Lê Lợi', 'Lê Lợi; Bình Định vương', 'exact', 1428, 1433, '1428–1433')",
                "INSERT INTO figures (id, source_key, kind, name, year_precision, birth_year, birth_year_estimated) VALUES (50, 'danh_nhan:50', 'figure', 'Trần Hưng Đạo', 'exact', 1228, 1228)",
                "INSERT INTO figures (id, source_key, kind, name, year_precision, birth_year_estimated) VALUES (51, 'danh_nhan:51', 'figure', 'Phạm 100% Trần_Thật', 'estimated', 1500)");
    }

    @Test
    void searchMatchesNameAndAliasesAccentInsensitivelyWithNamePrefixFirst() throws Exception {
        searchRows();
        assertEquals(List.of(50L), ids(ok("/figures/search", Map.of("q", "hung dao")).get("items")), "đ = d, case and accents ignored");
        assertEquals(List.of(72L), ids(ok("/figures/search", Map.of("q", "le loi")).get("items")), "birth name / other names");
        assertEquals(List.of(72L), ids(ok("/figures/search", Map.of("q", "  BÌNH   định ")).get("items")), "spaces collapsed");
        // "Trần Thái Tông" and "Trần Hưng Đạo" start with "trần"; "Phạm 100% Trần_Thật" only contains it
        assertEquals(List.of(20L, 50L, 51L), ids(ok("/figures/search", Map.of("q", "trần")).get("items")));
        JsonNode hit = ok("/figures/search", Map.of("q", "Thái Tông")).get("items").get(0);
        assertEquals("Trần Thái Tông", hit.get("name").asText());
        assertEquals(1225, hit.get("anchorYear").asInt());
        assertTrue(ok("/figures/search", Map.of("q", "âu cơ")).get("items").get(0).get("anchorYear").isNull(), "unknown-time figures are found too");
        // LIKE wildcards in the query are literal
        assertEquals(List.of(51L), ids(ok("/figures/search", Map.of("q", "100%")).get("items")));
        assertEquals(List.of(51L), ids(ok("/figures/search", Map.of("q", "trần_t")).get("items")));
        assertEquals(List.of(51L), ids(ok("/figures/search", Map.of("q", "%")).get("items")), "not every row");
        assertEquals(List.of(51L), ids(ok("/figures/search", Map.of("q", "_")).get("items")), "not every row");
        // composed and decomposed Vietnamese input give the same result (macOS can send NFD)
        assertEquals(List.of(50L), ids(ok("/figures/search", Map.of("q", java.text.Normalizer.normalize("Hưng Đạo", java.text.Normalizer.Form.NFD))).get("items")));
    }

    @Test
    void servletPassesTheSearchQueryThrough() throws Exception {
        searchRows();
        FiguresServlet servlet = new FiguresServlet();
        javax.servlet.ServletContext context = proxy(javax.servlet.ServletContext.class,
                (m, args) -> "getAttribute".equals(m) && FiguresServlet.API_ATTRIBUTE.equals(args[0]) ? api : null);
        servlet.init(proxy(javax.servlet.ServletConfig.class, (m, args) -> "getServletContext".equals(m) ? context : null));
        Map<String, String> params = Map.of("q", "hung dao", "ignored", "x");
        javax.servlet.http.HttpServletRequest req = proxy(javax.servlet.http.HttpServletRequest.class, (m, args) -> switch (m) {
            case "getPathInfo" -> "/figures/search";
            case "getParameter" -> params.get((String) args[0]);
            default -> null;
        });
        java.io.StringWriter out = new java.io.StringWriter();
        java.io.PrintWriter writer = new java.io.PrintWriter(out);
        Map<String, Object> calls = new java.util.HashMap<>();
        javax.servlet.http.HttpServletResponse resp = proxy(javax.servlet.http.HttpServletResponse.class, (m, args) -> {
            if ("getWriter".equals(m)) return writer;
            if (args != null && args.length > 0) calls.put(m, args[0]);
            return null;
        });
        servlet.doGet(req, resp);
        writer.flush();
        assertEquals(200, calls.get("setStatus"), out.toString());
        assertEquals(List.of(50L), ids(JSON.readTree(out.toString()).get("items")));
    }

    interface Answer {
        Object answer(String method, Object[] args);
    }

    @SuppressWarnings("unchecked")
    static <T> T proxy(Class<T> type, Answer answer) {
        return (T) java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (p, m, args) -> answer.answer(m.getName(), args));
    }

    @Test
    void searchReturnsAtMostTheConfiguredNumberOfResults() throws Exception {
        searchRows();
        assertEquals(3, ok("/figures/search", Map.of("q", "n")).get("items").size());
    }

    @Test
    void searchRejectsAMissingBlankOrTooLongQuery() throws Exception {
        for (Map<String, String> q : List.<Map<String, String>>of(Map.of(), Map.of("q", ""), Map.of("q", "   "), Map.of("q", "x".repeat(21)))) {
            ApiResponse r = api.handle("/figures/search", q);
            assertEquals(400, r.status(), q.toString());
            assertEquals("bad_request", JSON.readTree(r.json()).get("error").asText());
        }
        assertEquals(200, api.handle("/figures/search", Map.of("q", "x".repeat(20))).status());
    }

    @Test
    void pf09SecondReadIsServedFromRedis() throws Exception {
        JsonNode first = ok("/figures", Map.of("limit", "2"));
        try (var j = jedis.getResource()) {
            assertTrue(j.exists("figures:v1:chunk:start:2"));
            assertTrue(j.ttl("figures:v1:chunk:start:2") > 0);
        }
        sql("DELETE FROM figures WHERE id = 1"); // MySQL changes behind the cache's back
        assertEquals(first, ok("/figures", Map.of("limit", "2")));
        ok("/figures/20", Map.of());
        ok("/figures/unknown", Map.of());
        try (var j = jedis.getResource()) {
            assertTrue(j.exists("figure:v1:20"));
            assertTrue(j.exists("figures:v1:unknown"));
        }
    }

    @Test
    void pf10VersionBumpUsesNewKeys() throws Exception {
        ok("/figures", Map.of("limit", "2"));
        sql("DELETE FROM figures WHERE id = 1", "UPDATE dataset_meta SET version = 2");
        assertEquals(List.of(1L, 20L), ids(ok("/figures", Map.of("limit", "2")).get("items")), "version cached in-process until TTL");
        clock.advance(Duration.ofSeconds(61));
        assertEquals(2, ok("/dataset-version", Map.of()).get("version").asInt());
        assertEquals(List.of(20L, 10L), ids(ok("/figures", Map.of("limit", "2")).get("items")));
        try (var j = jedis.getResource()) {
            assertTrue(j.exists("figures:v2:chunk:start:2"));
        }
    }

    @Test
    void pf11RedisDownServesMySqlAndLogsWarning() throws Exception {
        List<LogRecord> logs = new ArrayList<>();
        Handler h = new Handler() {
            @Override public void publish(LogRecord r) { logs.add(r); }
            @Override public void flush() { }
            @Override public void close() { }
        };
        Logger logger = Logger.getLogger(RedisFigureCache.class.getName());
        logger.addHandler(h);
        try (JedisPool dead = new JedisPool(new JedisPoolConfig(), "127.0.0.1", 1, 500)) {
            FiguresApi noRedis = new FiguresApi(new FigureRepository(dataSource), new RedisFigureCache(dead), new ApiSettings(3, 300, 60, 3, 20), clock);
            ApiResponse r = noRedis.handle("/figures", Map.of("limit", "2"));
            assertEquals(200, r.status());
            assertEquals(List.of(1L, 20L), ids(JSON.readTree(r.json()).get("items")));
            assertEquals(200, noRedis.handle("/figures/20", Map.of()).status());
        } finally {
            logger.removeHandler(h);
        }
        assertTrue(logs.stream().anyMatch(r -> r.getLevel() == Level.WARNING), "a warning must be logged");
    }

    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        void advance(Duration d) { now = now.plus(d); }
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
