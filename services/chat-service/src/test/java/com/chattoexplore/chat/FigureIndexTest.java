package com.chattoexplore.chat;

import static org.junit.jupiter.api.Assertions.*;

import com.chattoexplore.chat.AgentApi.*;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** Hybrid search on real MySQL 8.4 as chat_ro (ADR 0006/0007; CH-04, CH-05). */
@Testcontainers
class FigureIndexTest {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withCommand("--innodb-ft-min-token-size=1");

    static HikariDataSource chatRo;

    static byte[] vec(float... v) {
        ByteBuffer b = ByteBuffer.allocate(v.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (float f : v) b.putFloat(f);
        return b.array();
    }

    static void root(String... sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword()); Statement s = c.createStatement()) {
            for (String q : sql) s.executeUpdate(q);
        }
    }

    static void vector(long id, float... v) throws SQLException {
        try (Connection c = DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword());
                PreparedStatement ps = c.prepareStatement("REPLACE INTO figure_embeddings (figure_id, vector, model) VALUES (?, ?, 'test')")) {
            ps.setLong(1, id);
            ps.setBytes(2, vec(v));
            ps.executeUpdate();
        }
    }

    @BeforeAll
    static void setUp() throws Exception {
        Flyway.configure().dataSource(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword()).defaultSchema(MYSQL.getDatabaseName())
                .locations("filesystem:../../db/migrations")
                .placeholders(Map.of("app_rw_password", "app-pw", "chat_ro_password", "ro-pw")).load().migrate();
        root("INSERT INTO figures (id, source_key, kind, name, other_names, birth_year, death_year, year_precision, birth_year_estimated, short_info, detail_md, wiki_url)"
                        + " VALUES (1, 'danh_nhan:1', 'figure', 'Trần Hưng Đạo', 'Hưng Đạo Vương', 1228, 1300, 'exact', 1228,"
                        + " 'Quốc công tiết chế nhà Trần', 'Ông lãnh đạo quân dân Đại Việt ' , 'https://vi.wikipedia.org/wiki/Tr%E1%BA%A7n_H%C6%B0ng_%C4%90%E1%BA%A1o')",
                "INSERT INTO figures (id, source_key, kind, name, year_precision, birth_year_estimated, short_info, detail_md)"
                        + " VALUES (2, 'danh_nhan:2', 'figure', 'Nguyễn Trãi', 'exact', 1380, 'Nhà văn hoá, tác giả Bình Ngô đại cáo', '" + "x".repeat(900) + "')",
                "INSERT INTO figures (id, source_key, kind, name, title, reign_start, reign_end, reign_text, year_precision, birth_year, death_year)"
                        + " VALUES (3, 'nguyen_thu:1', 'ruler', 'Ngô Quyền', 'Ngô Tiền Chúa', 939, 944, '939–944', 'exact', 898, 944)",
                "INSERT INTO dataset_meta (id, version, sha256) VALUES (1, 1, REPEAT('a', 64))");
        vector(1, 1, 0, 0, 0);
        vector(2, 0, 1, 0, 0);
        vector(3, 0, 0, 1, 0);
        HikariConfig hc = new HikariConfig();
        hc.setJdbcUrl(MYSQL.getJdbcUrl());
        hc.setUsername("chat_ro");
        hc.setPassword("ro-pw");
        hc.setMaximumPoolSize(2);
        chatRo = new HikariDataSource(hc);
    }

    @AfterAll
    static void tearDown() {
        chatRo.close();
    }

    static FigureIndex index(FigureIndex.Embedder e) {
        return new FigureIndex(chatRo, e, 2, 10, 60, 500);
    }

    @Test
    void ch04KeywordSearchIgnoresDiacritics() throws Exception {
        SearchResult r = index(q -> new float[] {0, 0, 0, 1}).search("tran hung dao");
        assertEquals(1L, r.hits().get(0).id());
        assertEquals("1228–1300", r.hits().get(0).years());
        assertNull(r.note());
    }

    @Test
    void ch05SemanticSearchFindsAPersonWithoutTheirName() throws Exception {
        SearchResult r = index(q -> new float[] {0.9f, 0.1f, 0, 0}).search("vị tướng ba lần đánh thắng quân Nguyên");
        assertEquals(1L, r.hits().get(0).id());
        assertEquals(0.9, r.hits().get(0).score(), 1e-6);
        assertEquals(2, r.hits().size());
    }

    @Test
    void withoutEmbeddingsTheSearchSaysItIsKeywordOnly() throws Exception {
        SearchResult r = index(q -> {
            throw new ToolFailure("embedding-service unavailable at x:1");
        }).search("Ngô Quyền");
        assertEquals(3L, r.hits().get(0).id());
        assertEquals(0.0, r.hits().get(0).score());
        assertEquals("trị vì 939–944", r.hits().get(0).years().substring(r.hits().get(0).years().indexOf("trị")));
        assertTrue(r.note().contains("embedding-service unavailable"));
    }

    @Test
    void vectorsReloadWhenTheDatasetVersionChanges() throws Exception {
        FigureIndex idx = index(q -> new float[] {0, 0, 0, 1});
        assertTrue(idx.search("zzz").hits().stream().allMatch(h -> h.score() == 0.0));
        vector(2, 0, 0, 0, 1);
        root("UPDATE dataset_meta SET version = 2 WHERE id = 1");
        try {
            assertEquals(2L, idx.search("zzz").hits().get(0).id());
        } finally {
            vector(2, 0, 1, 0, 0);
            root("UPDATE dataset_meta SET version = 3 WHERE id = 1");
        }
    }

    @Test
    void getFigureReturnsTheRecordWithoutEstimatedYearsAndCapsTheDetail() throws Exception {
        FigureRecord r = index(q -> new float[4]).get(2).orElseThrow();
        assertEquals(1380, r.anchorYear());
        assertEquals("không rõ năm sinh, năm mất", r.fields().get("years"));
        assertEquals("1228–1300", FigureIndex.years("figure", 1228, 1300, "exact", null));
        assertEquals("khoảng 257 TCN–207 TCN", FigureIndex.years("figure", -257, -207, "circa", null));
        assertEquals("truyền thuyết; trị vì 2879 TCN–258 TCN", FigureIndex.years("ruler", null, null, "legendary", "2879 TCN–258 TCN"));
        assertFalse(r.fields().toString().contains("1380"));
        assertEquals(501, ((String) r.fields().get("detail")).length());
        assertTrue(index(q -> new float[4]).get(999).isEmpty());
    }

    @Test
    void chatRoCannotWrite() {
        assertThrows(SQLException.class, () -> {
            try (Connection c = chatRo.getConnection(); Statement s = c.createStatement()) {
                s.executeUpdate("UPDATE figures SET name = 'x' WHERE id = 1");
            }
        });
    }
}
