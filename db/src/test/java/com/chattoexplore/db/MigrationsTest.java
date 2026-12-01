package com.chattoexplore.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** Applies db/migrations to MySQL 8.4 and checks the schema contract (DataPipeline §5, Platform §5, PF-13). */
@Testcontainers
class MigrationsTest {

    static final String APP_RW_PASSWORD = "test-app-rw-pw";
    static final String CHAT_RO_PASSWORD = "test-chat-ro-pw";

    // Same server flag as compose.yaml: Vietnamese syllables are often 1–2 letters (Lê, Lý, Hồ).
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withCommand("--innodb-ft-min-token-size=1");

    static MigrateResult firstRun;

    static Flyway flyway() {
        return Flyway.configure()
                .dataSource(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword())
                .defaultSchema(MYSQL.getDatabaseName())
                .locations("filesystem:migrations")
                .placeholders(Map.of("app_rw_password", APP_RW_PASSWORD, "chat_ro_password", CHAT_RO_PASSWORD))
                .load();
    }

    @BeforeAll
    static void migrate() throws Exception {
        firstRun = flyway().migrate();
        try (Connection c = root(); Statement s = c.createStatement()) {
            s.executeUpdate("INSERT INTO figures (source_key, kind, name, year_precision, reign_start, reign_end, birth_year, death_year, birth_year_estimated, short_info, detail_md)"
                    + " VALUES ('nguyen_thu:56', 'ruler', 'Trần Thái Tông', 'exact', 1225, 1258, 1218, 1277, 1218, 'Vua đầu tiên nhà Trần', 'Trần Cảnh lên ngôi năm 1225.')");
            s.executeUpdate("INSERT INTO figures (source_key, kind, name, year_precision, birth_year_estimated, short_info, detail_md)"
                    + " VALUES ('danh_nhan:4', 'figure', 'Trần Hưng Đạo', 'exact', 1228, 'Đại tướng, ba lần đánh thắng quân Nguyên', 'Hưng Đạo Đại Vương.')");
            s.executeUpdate("INSERT INTO figures (source_key, kind, name, year_precision, birth_year_estimated, short_info)"
                    + " VALUES ('danh_nhan:30', 'figure', 'Lê Văn Hưu', 'exact', 1230, 'Sử gia')");
            s.executeUpdate("INSERT INTO figures (source_key, kind, name, year_precision, short_info)"
                    + " VALUES ('danh_nhan:1', 'figure', 'Âu Cơ', 'legendary', 'Mẹ Âu Cơ')");
        }
    }

    static Connection root() throws SQLException {
        return DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword());
    }

    static Connection as(String user, String password) throws SQLException {
        return DriverManager.getConnection(MYSQL.getJdbcUrl(), user, password);
    }

    static List<String> column(Connection c, String sql) throws SQLException {
        List<String> out = new ArrayList<>();
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) out.add(rs.getString(1));
        }
        return out;
    }

    @Test
    void migrationsApplyOnceAndRerunIsNoOp() {
        assertTrue(firstRun.success);
        assertEquals(3, firstRun.migrationsExecuted);
        assertEquals(0, flyway().migrate().migrationsExecuted);
        assertEquals(0, flyway().validateWithResult().invalidMigrations.size());
    }

    @Test
    void tablesExistWithAccentInsensitiveCollation() throws Exception {
        try (Connection c = root()) {
            List<String> tables = column(c, "SELECT CONCAT(table_name, ':', table_collation) FROM information_schema.tables"
                    + " WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history' ORDER BY table_name");
            assertEquals(List.of("chat_messages:utf8mb4_0900_ai_ci", "dataset_meta:utf8mb4_0900_ai_ci", "figure_embeddings:utf8mb4_0900_ai_ci",
                    "figures:utf8mb4_0900_ai_ci", "users:utf8mb4_0900_ai_ci"), tables);
        }
    }

    @Test
    void anchorYearIsReignStartForRulersAndEstimatedBirthForFigures() throws Exception {
        try (Connection c = root()) {
            assertEquals(List.of("danh_nhan:1:null", "nguyen_thu:56:1225", "danh_nhan:4:1228", "danh_nhan:30:1230"),
                    column(c, "SELECT CONCAT(source_key, ':', IFNULL(anchor_year, 'null')) FROM figures ORDER BY anchor_year, kind, id"));
            List<String> plan = column(c, "EXPLAIN SELECT id FROM figures WHERE (anchor_year, id) > (1225, 0) ORDER BY anchor_year, id LIMIT 10");
            assertEquals(1, plan.size());
        }
    }

    @Test
    void aliasAndAttributionColumnsHoldLongText() throws Exception {
        try (Connection c = root()) {
            assertEquals(List.of("image_author:text", "other_names:text"), column(c, "SELECT CONCAT(column_name, ':', data_type)"
                    + " FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'figures'"
                    + " AND column_name IN ('other_names', 'image_author') ORDER BY column_name"));
        }
    }

    @Test
    void keysetIndexExists() throws Exception {
        try (Connection c = root()) {
            assertEquals(List.of("anchor_year", "kind", "id"), column(c, "SELECT column_name FROM information_schema.statistics"
                    + " WHERE table_schema = DATABASE() AND table_name = 'figures' AND index_name = 'idx_figures_anchor' ORDER BY seq_in_index"));
        }
    }

    @Test
    void rulerWithoutReignIsRejected() throws Exception {
        try (Connection c = root(); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.executeUpdate(
                    "INSERT INTO figures (source_key, kind, name, year_precision) VALUES ('nguyen_thu:999', 'ruler', 'X', 'unknown')"));
        }
    }

    @Test
    void deathBeforeBirthIsRejected() throws Exception {
        try (Connection c = root(); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.executeUpdate(
                    "INSERT INTO figures (source_key, kind, name, year_precision, birth_year, death_year) VALUES ('danh_nhan:998', 'figure', 'X', 'exact', 1300, 1250)"));
        }
    }

    @Test
    void sourceKeyIsUnique() throws Exception {
        try (Connection c = root(); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.executeUpdate(
                    "INSERT INTO figures (source_key, kind, name, year_precision) VALUES ('danh_nhan:4', 'figure', 'Dup', 'unknown')"));
        }
    }

    @Test
    void datasetMetaHoldsOneRow() throws Exception {
        try (Connection c = root(); Statement s = c.createStatement()) {
            s.executeUpdate("INSERT INTO dataset_meta (id, version, sha256) VALUES (1, 1, REPEAT('a', 64))");
            assertThrows(SQLException.class, () -> s.executeUpdate("INSERT INTO dataset_meta (id, version, sha256) VALUES (2, 1, REPEAT('b', 64))"));
            s.executeUpdate("DELETE FROM dataset_meta");
        }
    }

    @Test
    void fulltextSearchIsAccentInsensitiveAndFindsShortSyllables() throws Exception {
        try (Connection c = root()) {
            assertEquals(List.of("danh_nhan:4"), column(c,
                    "SELECT source_key FROM figures WHERE MATCH(name, other_names, short_info, detail_md) AGAINST ('+tran +hung +dao' IN BOOLEAN MODE)"));
            assertEquals(List.of("danh_nhan:30"), column(c,
                    "SELECT source_key FROM figures WHERE MATCH(name, other_names, short_info, detail_md) AGAINST ('+le +van' IN BOOLEAN MODE)"));
        }
    }

    @Test
    void pf13ChatRoCanOnlyReadSharedFigureData() throws Exception {
        try (Connection c = as("chat_ro", CHAT_RO_PASSWORD); Statement s = c.createStatement()) {
            assertEquals(4, column(c, "SELECT id FROM figures").size());
            column(c, "SELECT figure_id FROM figure_embeddings");
            column(c, "SELECT version FROM dataset_meta");
            assertThrows(SQLException.class, () -> s.executeUpdate(
                    "INSERT INTO figures (source_key, kind, name, year_precision) VALUES ('danh_nhan:997', 'figure', 'X', 'unknown')"));
            assertThrows(SQLException.class, () -> s.executeUpdate("UPDATE figures SET name = 'X'"));
            assertThrows(SQLException.class, () -> s.executeUpdate("DELETE FROM figures"));
            assertThrows(SQLException.class, () -> column(c, "SELECT password_hash FROM users"));
            assertThrows(SQLException.class, () -> column(c, "SELECT content FROM chat_messages"));
        }
    }

    @Test
    void appRwCanWriteDataButNotChangeSchema() throws Exception {
        try (Connection c = as("app_rw", APP_RW_PASSWORD); Statement s = c.createStatement()) {
            s.executeUpdate("INSERT INTO users (username, password_hash, full_name) VALUES ('an_nguyen', '$2a$10$abcdefghijklmnopqrstuv', 'An Nguyễn')");
            s.executeUpdate("INSERT INTO chat_messages (username, role, content) VALUES ('an_nguyen', 'user', 'Xin chào')");
            assertEquals(List.of("Xin chào"), column(c, "SELECT content FROM chat_messages WHERE username = 'an_nguyen'"));
            assertThrows(SQLException.class, () -> s.executeUpdate("INSERT INTO chat_messages (username, role, content) VALUES ('nobody', 'user', 'x')"));
            assertThrows(SQLException.class, () -> s.executeUpdate("DROP TABLE chat_messages"));
            assertThrows(SQLException.class, () -> s.executeUpdate("CREATE TABLE t (id INT)"));
            assertThrows(SQLException.class, () -> s.executeUpdate("ALTER TABLE figures ADD COLUMN x INT"));
            s.executeUpdate("DELETE FROM users WHERE username = 'an_nguyen'");
            assertEquals(List.of(), column(c, "SELECT id FROM chat_messages WHERE username = 'an_nguyen'"));
        }
    }
}
