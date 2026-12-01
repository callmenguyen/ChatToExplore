package com.chattoexplore.web.auth;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Registration and login on the {@code users} table (Platform §4, ADR 0011). */
public final class AccountService {

    private static final Logger LOG = Logger.getLogger(AccountService.class.getName());
    private static final Pattern USERNAME_CHARS = Pattern.compile("[a-zA-Z0-9_]+");
    /** BCrypt only uses the first 72 bytes; longer passwords are rejected instead of silently truncated. */
    private static final int BCRYPT_MAX_BYTES = 72;
    static final String LOGIN_FAILED = "Thông tin đăng nhập không đúng";
    static final String SYSTEM_ERROR = "Lỗi hệ thống. Vui lòng thử lại sau";

    private final DataSource dataSource;
    private final PasswordEncoder encoder;
    /** Compared against when the user does not exist, so both failures take the same time. */
    private final String dummyHash;

    public AccountService(DataSource dataSource, PasswordEncoder encoder) {
        this.dataSource = dataSource;
        this.encoder = encoder;
        this.dummyHash = encoder.encode(UUID.randomUUID().toString());
    }

    public AuthResult register(String rawUsername, String password, String rawFullName) {
        String invalid = validate(rawUsername, password, rawFullName);
        if (invalid != null) {
            return AuthResult.fail(invalid);
        }
        String username = rawUsername.trim();
        String fullName = rawFullName.trim();
        try (Connection c = dataSource.getConnection();
                PreparedStatement ps = c.prepareStatement("INSERT INTO users (username, password_hash, full_name) VALUES (?, ?, ?)")) {
            ps.setString(1, username);
            ps.setString(2, encoder.encode(password));
            ps.setString(3, fullName);
            ps.executeUpdate();
            return new AuthResult(true, "Đăng ký thành công! Bạn có thể đăng nhập ngay bây giờ", username, fullName);
        } catch (SQLIntegrityConstraintViolationException e) {
            return AuthResult.fail("Tên đăng nhập đã tồn tại. Vui lòng chọn tên khác");
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "register failed", e);
            return AuthResult.fail(SYSTEM_ERROR);
        }
    }

    public AuthResult login(String rawUsername, String password) {
        if (rawUsername == null || password == null || rawUsername.isBlank() || password.isEmpty()) {
            return AuthResult.fail("Vui lòng nhập đầy đủ tài khoản và mật khẩu");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            encoder.matches("", dummyHash);
            return AuthResult.fail(LOGIN_FAILED);
        }
        try (Connection c = dataSource.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT username, password_hash, full_name FROM users WHERE username = ?")) {
            ps.setString(1, rawUsername.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    encoder.matches(password, dummyHash);
                    return AuthResult.fail(LOGIN_FAILED);
                }
                if (!encoder.matches(password, rs.getString("password_hash"))) {
                    return AuthResult.fail(LOGIN_FAILED);
                }
                return new AuthResult(true, "Đăng nhập thành công", rs.getString("username"), rs.getString("full_name"));
            }
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "login failed", e);
            return AuthResult.fail(SYSTEM_ERROR);
        }
    }

    /** For a logged-in user: the current password must match; the new one follows the registration rules. */
    public AuthResult changePassword(String username, String currentPassword, String newPassword) {
        String invalid = validatePassword(newPassword, "Mật khẩu mới phải có ít nhất 6 ký tự");
        if (invalid != null) {
            return AuthResult.fail(invalid);
        }
        AuthResult current = currentPassword == null ? AuthResult.fail(LOGIN_FAILED) : login(username, currentPassword);
        if (!current.success()) {
            return AuthResult.fail(SYSTEM_ERROR.equals(current.message()) ? SYSTEM_ERROR : "Mật khẩu hiện tại không đúng");
        }
        return update("UPDATE users SET password_hash = ? WHERE username = ?", encoder.encode(newPassword), current.username(),
                new AuthResult(true, "Đổi mật khẩu thành công", current.username(), current.fullName()));
    }

    /** For a logged-in user. */
    public AuthResult updateFullName(String username, String rawFullName) {
        String invalid = validateFullName(rawFullName);
        if (invalid != null) {
            return AuthResult.fail(invalid);
        }
        String fullName = rawFullName.trim();
        return update("UPDATE users SET full_name = ? WHERE username = ?", fullName, username,
                new AuthResult(true, "Cập nhật thông tin thành công", username, fullName));
    }

    private AuthResult update(String sql, String value, String username, AuthResult onSuccess) {
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, value);
            ps.setString(2, username);
            return ps.executeUpdate() == 1 ? onSuccess : AuthResult.fail(SYSTEM_ERROR);
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "account update failed", e);
            return AuthResult.fail(SYSTEM_ERROR);
        }
    }

    static String validate(String username, String password, String fullName) {
        if (username == null || username.isBlank()) return "Vui lòng nhập tên đăng nhập";
        if (password == null || password.isEmpty()) return "Vui lòng nhập mật khẩu";
        if (fullName == null || fullName.isBlank()) return "Vui lòng nhập họ và tên";
        String u = username.trim();
        if (u.length() < 3 || u.length() > 50) return "Tên đăng nhập phải có từ 3 đến 50 ký tự";
        if (!USERNAME_CHARS.matcher(u).matches()) return "Tên đăng nhập chỉ được chứa chữ cái, số và dấu gạch dưới";
        String p = validatePassword(password, "Mật khẩu phải có ít nhất 6 ký tự");
        return p != null ? p : validateFullName(fullName);
    }

    private static String validatePassword(String password, String tooShort) {
        if (password == null || password.length() < 6) return tooShort;
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) return "Mật khẩu quá dài (tối đa 72 byte)";
        return null;
    }

    private static String validateFullName(String fullName) {
        if (fullName == null || fullName.isBlank()) return "Vui lòng nhập họ và tên";
        String f = fullName.trim();
        if (f.codePointCount(0, f.length()) > 100) return "Họ và tên tối đa 100 ký tự";
        return null;
    }
}
