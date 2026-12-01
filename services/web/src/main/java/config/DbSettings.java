package config;

import com.chattoexplore.config.Config;

/** MySQL connection settings for web, read from config.json + environment (ADR 0013). User is app_rw (ADR 0011). */
public record DbSettings(String jdbcUrl, String user, String password, int maxPoolSize) {

    public static DbSettings from(Config config) {
        String url = "jdbc:mysql://" + config.getString("web.db.host") + ":" + config.getInt("web.db.port") + "/"
                + config.getString("web.db.name") + "?characterEncoding=UTF-8&connectionTimeZone=UTC";
        return new DbSettings(url, config.getString("web.db.user"), config.secret("DB_APP_RW_PASSWORD"),
                config.getInt("web.db.pool.maxSize"));
    }

    /** Never print the password. */
    @Override
    public String toString() {
        return "DbSettings[jdbcUrl=" + jdbcUrl + ", user=" + user + ", maxPoolSize=" + maxPoolSize + "]";
    }
}
