package com.chattoexplore.web.figures;

import com.chattoexplore.config.Config;

/** Read-API settings from config.json (no defaults in code). */
public record ApiSettings(int maxChunkSize, int cacheTtlSeconds, int versionTtlSeconds) {

    public static ApiSettings from(Config config) {
        return new ApiSettings(config.getInt("timeline.maxChunkSize"), config.getInt("cache.ttlSeconds"),
                config.getInt("cache.versionTtlSeconds"));
    }
}
