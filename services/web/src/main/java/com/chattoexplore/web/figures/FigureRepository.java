package com.chattoexplore.web.figures;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;

/** Read-only queries on {@code figures} / {@code dataset_meta}. Order: anchor_year, kind (ruler first), id. */
public final class FigureRepository {

    public record Chunk(List<CardDto> items, Cursor next) {
    }

    private static final String CARD_COLUMNS = "id, kind, name, title, image_thumb_url, birth_year, death_year, "
            + "year_precision, reign_start, reign_end, reign_text, anchor_year, short_info";
    private static final String DETAIL_COLUMNS = CARD_COLUMNS + ", birth_name, other_names, dynasty, period, category, "
            + "hometown, detail_md, image_url, image_author, image_license, image_source_url, wiki_url, wikidata_id, "
            + "birth_year_estimated";
    // ENUM('ruler','figure'): in a numeric context kind is its index (ruler = 1, figure = 2), which is the index order.
    private static final String CHUNK_START = "SELECT " + CARD_COLUMNS + " FROM figures WHERE anchor_year IS NOT NULL "
            + "ORDER BY anchor_year, kind, id LIMIT ?";
    private static final String CHUNK_AFTER = "SELECT " + CARD_COLUMNS + " FROM figures WHERE anchor_year IS NOT NULL "
            + "AND (anchor_year > ? OR (anchor_year = ? AND (kind > ? OR (kind = ? AND id > ?)))) "
            + "ORDER BY anchor_year, kind, id LIMIT ?";

    // name / birth_name / other_names are utf8mb4_0900_ai_ci: case- and accent-insensitive, đ = d.
    // Names that start with the query first, then names that contain it, then alias-only matches; ties in timeline order.
    private static final String SEARCH = "SELECT " + CARD_COLUMNS + " FROM figures "
            + "WHERE name LIKE ? OR birth_name LIKE ? OR other_names LIKE ? "
            + "ORDER BY CASE WHEN name LIKE ? THEN 0 WHEN name LIKE ? THEN 1 ELSE 2 END, "
            + "anchor_year IS NULL, anchor_year, kind, id LIMIT ?";

    private final DataSource dataSource;

    public FigureRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public int datasetVersion() throws SQLException {
        try (Connection c = dataSource.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT version FROM dataset_meta WHERE id = 1");
                ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new SQLException("dataset_meta is empty: the seeder has not run");
            }
            return rs.getInt(1);
        }
    }

    public Chunk chunk(Cursor after, int limit) throws SQLException {
        try (Connection c = dataSource.getConnection()) {
            PreparedStatement ps;
            if (after == null) {
                ps = c.prepareStatement(CHUNK_START);
                ps.setInt(1, limit + 1);
            } else {
                int kindIndex = kindIndexAt(c, after);
                ps = c.prepareStatement(CHUNK_AFTER);
                ps.setInt(1, after.anchorYear());
                ps.setInt(2, after.anchorYear());
                ps.setInt(3, kindIndex);
                ps.setInt(4, kindIndex);
                ps.setLong(5, after.id());
                ps.setInt(6, limit + 1);
            }
            List<CardDto> items = new ArrayList<>();
            try (ps; ResultSet rs = ps.executeQuery()) {
                while (rs.next()) items.add(card(rs));
            }
            if (items.size() <= limit) {
                return new Chunk(items, null);
            }
            items.remove(items.size() - 1);
            CardDto last = items.get(items.size() - 1);
            return new Chunk(items, new Cursor(last.anchorYear(), last.id()));
        }
    }

    /** The cursor must point at an existing timeline card; otherwise the client sent a stale or forged cursor. */
    private static int kindIndexAt(Connection c, Cursor cursor) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT kind + 0 FROM figures WHERE id = ? AND anchor_year = ?")) {
            ps.setLong(1, cursor.id());
            ps.setInt(2, cursor.anchorYear());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new BadRequestException("cursor does not point at a figure on the timeline");
                }
                return rs.getInt(1);
            }
        }
    }

    public List<CardDto> unknown() throws SQLException {
        try (Connection c = dataSource.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT " + CARD_COLUMNS + " FROM figures WHERE anchor_year IS NULL ORDER BY name, id");
                ResultSet rs = ps.executeQuery()) {
            List<CardDto> items = new ArrayList<>();
            while (rs.next()) items.add(card(rs));
            return items;
        }
    }

    public List<CardDto> search(String query, int limit) throws SQLException {
        String literal = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        String contains = "%" + literal + "%";
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(SEARCH)) {
            ps.setString(1, contains);
            ps.setString(2, contains);
            ps.setString(3, contains);
            ps.setString(4, literal + "%");
            ps.setString(5, contains);
            ps.setInt(6, limit);
            List<CardDto> items = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) items.add(card(rs));
            }
            return items;
        }
    }

    public Optional<FigureDto> byId(long id) throws SQLException {
        try (Connection c = dataSource.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT " + DETAIL_COLUMNS + " FROM figures WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                CardDto k = card(rs);
                return Optional.of(new FigureDto(k.id(), k.kind(), k.name(), k.title(), k.imageThumbUrl(), k.birthYear(),
                        k.deathYear(), k.yearPrecision(), k.reignStart(), k.reignEnd(), k.reignText(), k.anchorYear(),
                        k.shortInfo(), k.legendary(), rs.getString("birth_name"), rs.getString("other_names"),
                        rs.getString("dynasty"), rs.getString("period"), rs.getString("category"), rs.getString("hometown"),
                        rs.getString("detail_md"), rs.getString("image_url"), rs.getString("image_author"),
                        rs.getString("image_license"), rs.getString("image_source_url"), rs.getString("wiki_url"),
                        rs.getString("wikidata_id"), integer(rs, "birth_year_estimated")));
            }
        }
    }

    private static CardDto card(ResultSet rs) throws SQLException {
        String precision = rs.getString("year_precision");
        return new CardDto(rs.getLong("id"), rs.getString("kind"), rs.getString("name"), rs.getString("title"),
                rs.getString("image_thumb_url"), integer(rs, "birth_year"), integer(rs, "death_year"), precision,
                integer(rs, "reign_start"), integer(rs, "reign_end"), rs.getString("reign_text"),
                integer(rs, "anchor_year"), rs.getString("short_info"), "legendary".equals(precision));
    }

    private static Integer integer(ResultSet rs, String column) throws SQLException {
        int v = rs.getInt(column);
        return rs.wasNull() ? null : v;
    }
}
