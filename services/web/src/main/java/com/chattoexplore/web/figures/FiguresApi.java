package com.chattoexplore.web.figures;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.SQLException;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * The figure read API (Timeline §5, FigureDetail §5) without the servlet plumbing: path + query in, status + JSON out.
 * Cache-aside with keys that carry the dataset version (Platform §3.2, ADR 0008).
 */
public final class FiguresApi {

    private static final Logger LOG = Logger.getLogger(FiguresApi.class.getName());
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern ID = Pattern.compile("\\d{1,18}");
    private static final Pattern LIMIT = Pattern.compile("\\d{1,9}");

    private final FigureRepository repository;
    private final FigureCache cache;
    private final ApiSettings settings;
    private final Clock clock;

    private int version;
    private Instant versionFetchedAt;

    public FiguresApi(FigureRepository repository, FigureCache cache, ApiSettings settings, Clock clock) {
        this.repository = repository;
        this.cache = cache;
        this.settings = settings;
        this.clock = clock;
    }

    public ApiResponse handle(String path, Map<String, String> query) {
        try {
            if ("/dataset-version".equals(path)) {
                return ok(json(Map.of("version", currentVersion())));
            }
            if ("/figures".equals(path)) {
                return chunk(query);
            }
            if ("/figures/search".equals(path)) {
                return search(query.get("q"));
            }
            if ("/figures/unknown".equals(path)) {
                return ok(cached("figures:v" + currentVersion() + ":unknown", () -> json(Map.of("items", repository.unknown()))));
            }
            if (path != null && path.startsWith("/figures/")) {
                return detail(path.substring("/figures/".length()));
            }
            return error(404, "not_found", "no such endpoint");
        } catch (BadRequestException e) {
            return error(400, "bad_request", e.getMessage());
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "figure read failed for " + path, e);
            return error(500, "internal", "database error");
        }
    }

    private ApiResponse chunk(Map<String, String> query) throws SQLException {
        String rawLimit = query.get("limit");
        if (rawLimit == null || !LIMIT.matcher(rawLimit).matches()) {
            throw new BadRequestException("limit must be a positive integer");
        }
        int limit = Integer.parseInt(rawLimit);
        if (limit < 1 || limit > settings.maxChunkSize()) {
            throw new BadRequestException("limit must be between 1 and " + settings.maxChunkSize());
        }
        String rawAfter = query.get("after");
        Cursor after = rawAfter == null ? null : Cursor.parse(rawAfter);
        String key = "figures:v" + currentVersion() + ":chunk:" + (after == null ? "start" : after.format()) + ":" + limit;
        return ok(cached(key, () -> {
            FigureRepository.Chunk c = repository.chunk(after, limit);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("items", c.items());
            body.put("next", c.next() == null ? null : c.next().format());
            return json(body);
        }));
    }

    /**
     * Name lookup for the top-bar search. Not cached: queries are open-ended (one key per keystroke would flood Redis)
     * and a LIKE scan over the ~650 figures takes milliseconds.
     */
    private ApiResponse search(String rawQuery) throws SQLException {
        String q = rawQuery == null ? "" : Normalizer.normalize(rawQuery, Normalizer.Form.NFC).strip().replaceAll("\\s+", " ");
        if (q.isEmpty()) {
            throw new BadRequestException("q must not be empty");
        }
        if (q.length() > settings.searchMaxQueryChars()) {
            throw new BadRequestException("q must be at most " + settings.searchMaxQueryChars() + " characters");
        }
        return ok(json(Map.of("items", repository.search(q, settings.searchMaxResults()))));
    }

    private ApiResponse detail(String rawId) throws SQLException {
        if (!ID.matcher(rawId).matches()) {
            throw new BadRequestException("figure id must be a positive integer");
        }
        long id = Long.parseLong(rawId);
        String key = "figure:v" + currentVersion() + ":" + id;
        Optional<String> hit = cache.get(key);
        if (hit.isPresent()) {
            return ok(hit.get());
        }
        Optional<FigureDto> figure = repository.byId(id);
        if (figure.isEmpty()) {
            return error(404, "not_found", "no figure with id " + id);
        }
        String body = json(figure.get());
        cache.put(key, body, settings.cacheTtlSeconds());
        return ok(body);
    }

    private synchronized int currentVersion() throws SQLException {
        Instant now = clock.instant();
        if (versionFetchedAt == null || Duration.between(versionFetchedAt, now).getSeconds() >= settings.versionTtlSeconds()) {
            version = repository.datasetVersion();
            versionFetchedAt = now;
        }
        return version;
    }

    private interface Loader {
        String load() throws SQLException;
    }

    private String cached(String key, Loader loader) throws SQLException {
        Optional<String> hit = cache.get(key);
        if (hit.isPresent()) {
            return hit.get();
        }
        String body = loader.load();
        cache.put(key, body, settings.cacheTtlSeconds());
        return body;
    }

    private static ApiResponse ok(String json) {
        return new ApiResponse(200, json);
    }

    private static ApiResponse error(int status, String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", code);
        body.put("message", message);
        return new ApiResponse(status, json(body));
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize API response", e);
        }
    }
}
