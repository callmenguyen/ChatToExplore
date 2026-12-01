package config;

import com.chattoexplore.config.Config;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;

/** Redis connection for the figure cache (ADR 0008). Password from .env (REDIS_PASSWORD). */
public record RedisSettings(String host, int port, int timeoutMillis, int maxPoolSize, String password) {

    public static RedisSettings from(Config config) {
        return new RedisSettings(config.getString("web.redis.host"), config.getInt("web.redis.port"),
                config.getInt("web.redis.timeoutMillis"), config.getInt("web.redis.pool.maxSize"),
                config.secret("REDIS_PASSWORD"));
    }

    public JedisPool pool() {
        JedisPoolConfig poolConfig = new JedisPoolConfig();
        poolConfig.setMaxTotal(maxPoolSize);
        return new JedisPool(poolConfig, host, port, timeoutMillis, password);
    }

    /** Never print the password. */
    @Override
    public String toString() {
        return "RedisSettings[host=" + host + ", port=" + port + ", timeoutMillis=" + timeoutMillis + ", maxPoolSize=" + maxPoolSize + "]";
    }
}
