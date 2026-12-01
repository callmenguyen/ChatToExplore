package com.chattoexplore.chat;

import com.chattoexplore.chat.AgentApi.FigureRecord;
import com.chattoexplore.chat.AgentApi.FigureTools;
import com.chattoexplore.chat.AgentApi.Hit;
import com.chattoexplore.chat.AgentApi.SearchResult;
import com.chattoexplore.chat.AgentApi.ToolFailure;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import javax.sql.DataSource;

/**
 * search_figures / get_figure over MySQL as chat_ro (ADR 0006, 0007): FULLTEXT (accent-insensitive) + dot product
 * over all bge-m3 vectors held in memory, merged by RRF. Vectors reload when dataset_meta.version changes.
 */
public final class FigureIndex implements FigureTools {

    public interface Embedder {
        float[] embed(String text) throws ToolFailure;
    }

    private static final Logger LOG = Logger.getLogger(FigureIndex.class.getName());
    private static final String MATCH = "MATCH(name, other_names, short_info, detail_md) AGAINST (? IN NATURAL LANGUAGE MODE)";
    private static final String CARD_COLUMNS = "id, name, kind, birth_year, death_year, year_precision, reign_text, short_info, anchor_year";

    private record Snapshot(int version, long[] ids, float[][] vectors) {}

    private final DataSource db;
    private final Embedder embedder;
    private final int topK;
    private final int candidates;
    private final int rrfK;
    private final int detailMaxChars;
    private Snapshot snapshot = new Snapshot(-1, new long[0], new float[0][]);

    public FigureIndex(DataSource db, Embedder embedder, int topK, int candidates, int rrfK, int detailMaxChars) {
        this.db = db;
        this.embedder = embedder;
        this.topK = topK;
        this.candidates = candidates;
        this.rrfK = rrfK;
        this.detailMaxChars = detailMaxChars;
    }

    @Override
    public synchronized SearchResult search(String query) throws ToolFailure {
        try (Connection c = db.getConnection()) {
            refresh(c);
            List<Long> keyword = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT id FROM figures WHERE " + MATCH + " ORDER BY " + MATCH + " DESC, id LIMIT ?")) {
                ps.setString(1, query);
                ps.setString(2, query);
                ps.setInt(3, candidates);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) keyword.add(rs.getLong(1));
                }
            }
            Map<Long, Double> cosine = new HashMap<>();
            List<Long> semantic = new ArrayList<>();
            String note = null;
            try {
                float[] q = embedder.embed(query);
                rankSemantic(q, cosine, semantic);
            } catch (ToolFailure e) {
                LOG.warning("Semantic search skipped: " + e.getMessage());
                note = "Chỉ tìm theo từ khoá vì không tính được vector câu hỏi (" + e.getMessage() + ")";
            }
            List<Long> merged = Rrf.merge(List.of(keyword, semantic), rrfK, topK);
            return new SearchResult(cards(c, merged, cosine), note);
        } catch (SQLException e) {
            throw new ToolFailure("database: " + e.getMessage());
        }
    }

    private void rankSemantic(float[] q, Map<Long, Double> cosine, List<Long> ranking) throws ToolFailure {
        Snapshot s = snapshot;
        if (s.ids.length > 0 && s.vectors[0].length != q.length) {
            throw new ToolFailure("query vector has " + q.length + " dimensions, stored vectors have " + s.vectors[0].length);
        }
        Integer[] order = new Integer[s.ids.length];
        double[] scores = new double[s.ids.length];
        for (int i = 0; i < s.ids.length; i++) {
            double dot = 0;
            float[] v = s.vectors[i];
            for (int j = 0; j < v.length; j++) dot += v[j] * q[j];
            scores[i] = dot;
            order[i] = i;
            cosine.put(s.ids[i], dot);
        }
        Arrays.sort(order, (a, b) -> Double.compare(scores[b], scores[a]));
        for (int i = 0; i < Math.min(candidates, order.length); i++) ranking.add(s.ids[order[i]]);
    }

    private void refresh(Connection c) throws SQLException {
        int version = -1;
        try (PreparedStatement ps = c.prepareStatement("SELECT version FROM dataset_meta WHERE id = 1"); ResultSet rs = ps.executeQuery()) {
            if (rs.next()) version = rs.getInt(1);
        }
        if (version == snapshot.version) return;
        List<Long> ids = new ArrayList<>();
        List<float[]> vectors = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT figure_id, vector FROM figure_embeddings ORDER BY figure_id");
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                ids.add(rs.getLong(1));
                vectors.add(EmbeddingClient.decode(rs.getBytes(2)));
            }
        }
        snapshot = new Snapshot(version, ids.stream().mapToLong(Long::longValue).toArray(), vectors.toArray(new float[0][]));
        LOG.info("Loaded " + ids.size() + " figure vectors for dataset version " + version);
    }

    private List<Hit> cards(Connection c, List<Long> ids, Map<Long, Double> cosine) throws SQLException {
        if (ids.isEmpty()) return List.of();
        String marks = ids.stream().map(i -> "?").collect(Collectors.joining(","));
        Map<Long, Hit> byId = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT " + CARD_COLUMNS + " FROM figures WHERE id IN (" + marks + ")")) {
            for (int i = 0; i < ids.size(); i++) ps.setLong(i + 1, ids.get(i));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long id = rs.getLong("id");
                    byId.put(id, new Hit(id, rs.getString("name"), rs.getString("kind"),
                            years(rs.getString("kind"), intOrNull(rs, "birth_year"), intOrNull(rs, "death_year"),
                                    rs.getString("year_precision"), rs.getString("reign_text")),
                            rs.getString("short_info"), cosine.getOrDefault(id, 0.0), intOrNull(rs, "anchor_year")));
                }
            }
        }
        return ids.stream().map(byId::get).filter(h -> h != null).toList();
    }

    @Override
    public Optional<FigureRecord> get(long id) throws ToolFailure {
        try (Connection c = db.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT id, name, kind, other_names, title, dynasty, period, birth_year, death_year,"
                        + " year_precision, reign_text, hometown, short_info, detail_md, anchor_year, wiki_url FROM figures WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                Map<String, Object> f = new LinkedHashMap<>();
                f.put("id", id);
                f.put("name", rs.getString("name"));
                f.put("kind", rs.getString("kind"));
                put(f, "otherNames", rs.getString("other_names"));
                put(f, "title", rs.getString("title"));
                put(f, "dynasty", rs.getString("dynasty"));
                put(f, "period", rs.getString("period"));
                f.put("years", years(rs.getString("kind"), intOrNull(rs, "birth_year"), intOrNull(rs, "death_year"),
                        rs.getString("year_precision"), rs.getString("reign_text")));
                put(f, "hometown", rs.getString("hometown"));
                put(f, "shortInfo", rs.getString("short_info"));
                String detail = rs.getString("detail_md");
                if (detail != null) {
                    f.put("detail", detail.length() > detailMaxChars ? detail.substring(0, detailMaxChars) + "…" : detail);
                }
                put(f, "wikipedia", rs.getString("wiki_url"));
                return Optional.of(new FigureRecord(id, intOrNull(rs, "anchor_year"), f));
            }
        } catch (SQLException e) {
            throw new ToolFailure("database: " + e.getMessage());
        }
    }

    /** Human-readable years; estimated birth years are never shown (CLAUDE.md fragile points). */
    static String years(String kind, Integer birth, Integer death, String precision, String reignText) {
        String life = switch (precision) {
            case "legendary" -> "truyền thuyết";
            case String p when birth == null && death == null -> "không rõ năm sinh, năm mất";
            case "circa" -> "khoảng " + span(birth, death);
            case "century" -> "thế kỷ (ước lượng) " + span(birth, death);
            default -> span(birth, death);
        };
        return "ruler".equals(kind) && reignText != null ? life + "; trị vì " + reignText : life;
    }

    private static String span(Integer a, Integer b) {
        return year(a) + "–" + year(b);
    }

    private static String year(Integer y) {
        if (y == null) return "?";
        return y < 0 ? (-y) + " TCN" : String.valueOf(y);
    }

    private static Integer intOrNull(ResultSet rs, String col) throws SQLException {
        int v = rs.getInt(col);
        return rs.wasNull() ? null : v;
    }

    private static void put(Map<String, Object> m, String k, String v) {
        if (v != null && !v.isBlank()) m.put(k, v);
    }
}
