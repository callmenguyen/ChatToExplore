package config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.zaxxer.hikari.HikariConfig;
import org.junit.jupiter.api.Test;

/**
 * In a standalone Tomcat the JDBC driver lives in WEB-INF/lib, which DriverManager's service loading does not
 * see ("No suitable driver" at startup in the Compose image). The pool must name the driver class itself.
 */
class DatabaseManagerTest {

    @Test
    void poolNamesTheMysqlDriverClass() {
        HikariConfig hikari = DatabaseManager.poolConfig(new DbSettings("jdbc:mysql://db:3306/x", "app_rw", "pw", 4));
        assertEquals("com.mysql.cj.jdbc.Driver", hikari.getDriverClassName());
        assertEquals("jdbc:mysql://db:3306/x", hikari.getJdbcUrl());
        assertEquals(4, hikari.getMaximumPoolSize());
    }
}
