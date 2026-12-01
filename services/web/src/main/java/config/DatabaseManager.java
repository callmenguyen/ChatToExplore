package config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Connection pool for web. Started by {@link StartupListener}; the schema is owned by Flyway (db/migrations),
 * never created at runtime.
 */
public final class DatabaseManager {

    private static volatile DatabaseManager instance;

    private final HikariDataSource dataSource;

    private DatabaseManager(DbSettings settings) {
        this.dataSource = new HikariDataSource(poolConfig(settings));
    }

    static HikariConfig poolConfig(DbSettings settings) {
        HikariConfig hikari = new HikariConfig();
        hikari.setPoolName("web-mysql");
        // Named explicitly: a standalone Tomcat does not register drivers from WEB-INF/lib with DriverManager.
        hikari.setDriverClassName("com.mysql.cj.jdbc.Driver");
        hikari.setJdbcUrl(settings.jdbcUrl());
        hikari.setUsername(settings.user());
        hikari.setPassword(settings.password());
        hikari.setMaximumPoolSize(settings.maxPoolSize());
        // Start even when MySQL is not up yet; connections are made on first use.
        hikari.setInitializationFailTimeout(-1);
        return hikari;
    }

    static synchronized void start(DbSettings settings) {
        if (instance != null) {
            throw new IllegalStateException("DatabaseManager already started");
        }
        instance = new DatabaseManager(settings);
    }

    public static DatabaseManager getInstance() {
        DatabaseManager current = instance;
        if (current == null) {
            throw new IllegalStateException("DatabaseManager not started (StartupListener did not run)");
        }
        return current;
    }

    public javax.sql.DataSource dataSource() {
        return dataSource;
    }

    public Connection getConnection() throws SQLException {
        return dataSource.getConnection();
    }

    static synchronized void stop() {
        if (instance != null) {
            instance.dataSource.close();
            instance = null;
        }
    }
}
