package com.chattoexplore.web.figures;

import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.exceptions.JedisException;

/**
 * Redis-backed cache. Redis unavailable → warning + miss, so callers read MySQL (intentional: real data, not a
 * placeholder; documented in CLAUDE.md "Fragile points").
 */
public final class RedisFigureCache implements FigureCache {

    private static final Logger LOG = Logger.getLogger(RedisFigureCache.class.getName());

    private final JedisPool pool;

    public RedisFigureCache(JedisPool pool) {
        this.pool = pool;
    }

    @Override
    public Optional<String> get(String key) {
        try (Jedis j = pool.getResource()) {
            return Optional.ofNullable(j.get(key));
        } catch (JedisException e) {
            LOG.log(Level.WARNING, "Redis unavailable, reading MySQL (get " + key + "): " + e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void put(String key, String json, int ttlSeconds) {
        try (Jedis j = pool.getResource()) {
            j.setex(key, ttlSeconds, json);
        } catch (JedisException e) {
            LOG.log(Level.WARNING, "Redis unavailable, not caching " + key + ": " + e.getMessage());
        }
    }
}
