package com.chattoexplore.web.figures;

import java.util.Optional;

/** Cache-aside store for serialized API responses. Implementations never throw: a broken cache is a miss. */
public interface FigureCache {
    Optional<String> get(String key);

    void put(String key, String json, int ttlSeconds);
}
