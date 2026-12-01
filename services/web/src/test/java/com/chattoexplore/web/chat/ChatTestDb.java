package com.chattoexplore.web.chat;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.testcontainers.mysql.MySQLContainer;

/** One migrated MySQL 8.4 for the chat tests, used as app_rw like web in production. */
final class ChatTestDb {

    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");
    private static HikariDataSource appRw;

    private ChatTestDb() {}

    static synchronized HikariDataSource appRw() {
        if (appRw == null) {
            MYSQL.start();
            Flyway.configure().dataSource(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword()).defaultSchema(MYSQL.getDatabaseName())
                    .locations("filesystem:../../db/migrations")
                    .placeholders(Map.of("app_rw_password", "app-pw", "chat_ro_password", "ro-pw")).load().migrate();
            HikariConfig hc = new HikariConfig();
            hc.setJdbcUrl(MYSQL.getJdbcUrl() + "?characterEncoding=UTF-8");
            hc.setUsername("app_rw");
            hc.setPassword("app-pw");
            hc.setMaximumPoolSize(4);
            appRw = new HikariDataSource(hc);
        }
        return appRw;
    }

    static void reset() throws Exception {
        appRw();
        try (Connection c = DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword()); Statement s = c.createStatement()) {
            s.executeUpdate("DELETE FROM chat_messages");
            s.executeUpdate("DELETE FROM users");
            s.executeUpdate("INSERT INTO users (username, password_hash, full_name) VALUES ('an', 'x', 'An'), ('binh', 'x', 'Bình')");
        }
    }
}
