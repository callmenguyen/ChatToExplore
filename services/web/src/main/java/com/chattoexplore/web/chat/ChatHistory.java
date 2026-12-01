package com.chattoexplore.web.chat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;

/** chat_messages (ChatAgent §5): only successful turns are stored; every read is scoped to one username (CH-15). */
public final class ChatHistory {

    public record Message(String role, String content) {
        public Map<String, Object> toMap() {
            return Map.of("role", role, "content", content);
        }
    }

    private final DataSource db;

    public ChatHistory(DataSource db) {
        this.db = db;
    }

    /** The last {@code turns} question/answer pairs of this user, oldest first. */
    public List<Message> recent(String username, int turns) throws SQLException {
        List<Message> out = new ArrayList<>();
        try (Connection c = db.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT role, content FROM chat_messages WHERE username = ? ORDER BY id DESC LIMIT ?")) {
            ps.setString(1, username);
            ps.setInt(2, turns * 2);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(new Message(rs.getString(1), rs.getString(2)));
            }
        }
        Collections.reverse(out);
        if (!out.isEmpty() && out.get(0).role().equals("assistant")) {
            out.remove(0); // the cut fell between a question and its answer
        }
        return out;
    }

    /** Saves the question and its answer together, or neither. */
    public void saveTurn(String username, String question, String answer) throws SQLException {
        try (Connection c = db.getConnection()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO chat_messages (username, role, content) VALUES (?, ?, ?)")) {
                ps.setString(1, username);
                ps.setString(2, "user");
                ps.setString(3, question);
                ps.addBatch();
                ps.setString(2, "assistant");
                ps.setString(3, answer);
                ps.addBatch();
                ps.executeBatch();
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }
}
