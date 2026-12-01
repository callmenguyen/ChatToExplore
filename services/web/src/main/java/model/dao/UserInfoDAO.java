package model.dao;

import config.DatabaseManager;
import model.bean.User;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class UserInfoDAO {

    private static final String SELECT_USER = "SELECT username, full_name FROM users WHERE username = ?";

    private final DatabaseManager dbManager;

    public UserInfoDAO() {
        this.dbManager = DatabaseManager.getInstance();
    }

    public User getUserByUsername(String username) {
        if (username == null) return null;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(SELECT_USER)) {

            stmt.setString(1, username);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    User u = new User();
                    u.setUsername(rs.getString("username"));
                    u.setFullName(rs.getString("full_name"));
                    return u;
                }
            }
        } catch (SQLException e) {
            System.err.println("Error in UserInfoDAO.getUserByUsername: " + e.getMessage());
        }
        return null;
    }


}

