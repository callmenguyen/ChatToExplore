package com.chattoexplore.web.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** Accounts against real MySQL 8.4 (Platform §4, ADR 0011; PF-04…PF-06). */
@Testcontainers
class AccountServiceTest {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    static HikariDataSource dataSource;
    static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(4); // low cost keeps tests fast
    AccountService accounts;

    @BeforeAll
    static void setUp() {
        Flyway.configure().dataSource(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword()).defaultSchema(MYSQL.getDatabaseName())
                .locations("filesystem:../../db/migrations")
                .placeholders(Map.of("app_rw_password", "app-pw", "chat_ro_password", "ro-pw")).load().migrate();
        HikariConfig hc = new HikariConfig();
        hc.setJdbcUrl(MYSQL.getJdbcUrl() + "?characterEncoding=UTF-8");
        hc.setUsername("app_rw");
        hc.setPassword("app-pw");
        hc.setMaximumPoolSize(2);
        dataSource = new HikariDataSource(hc);
    }

    @AfterAll
    static void tearDown() {
        dataSource.close();
    }

    @BeforeEach
    void clean() throws Exception {
        try (Connection c = DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword()); Statement s = c.createStatement()) {
            s.executeUpdate("DELETE FROM users");
        }
        accounts = new AccountService(dataSource, ENCODER);
    }

    static int userCount() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM users")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    static String stored(String column, String username) throws Exception {
        try (Connection c = dataSource.getConnection();
                var ps = c.prepareStatement("SELECT " + column + " FROM users WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    @Test
    void pf04RegisterStoresBcryptHashAndLoginWorks() throws Exception {
        AuthResult r = accounts.register("  nguoi_thu ", "matkhau123", " Người Thử ");
        assertTrue(r.success(), r.message());
        String hash = stored("password_hash", "nguoi_thu");
        assertTrue(hash.startsWith("$2"), "BCrypt hash expected, got " + hash);
        assertFalse(hash.contains("matkhau123"));
        assertTrue(ENCODER.matches("matkhau123", hash));
        assertEquals("Người Thử", stored("full_name", "nguoi_thu"));

        AuthResult login = accounts.login("nguoi_thu", "matkhau123");
        assertTrue(login.success());
        assertEquals("nguoi_thu", login.username());
        assertEquals("Người Thử", login.fullName());
    }

    @Test
    void pf05DuplicateIsRejectedAndNothingStored() throws Exception {
        assertTrue(accounts.register("an_b", "matkhau1", "An").success());
        AuthResult dup = accounts.register("an_b", "khac1234", "Người khác");
        assertFalse(dup.success());
        assertEquals("Tên đăng nhập đã tồn tại. Vui lòng chọn tên khác", dup.message());
        assertEquals(1, userCount());
        assertTrue(accounts.login("an_b", "matkhau1").success(), "original password unchanged");
    }

    @Test
    void pf05ValidationRejectsWithSpecificMessageAndStoresNothing() throws Exception {
        Map<String[], String> cases = Map.of(
                new String[] {"ab", "matkhau1", "A"}, "Tên đăng nhập phải có từ 3 đến 50 ký tự",
                new String[] {"a".repeat(51), "matkhau1", "A"}, "Tên đăng nhập phải có từ 3 đến 50 ký tự",
                new String[] {"người", "matkhau1", "A"}, "Tên đăng nhập chỉ được chứa chữ cái, số và dấu gạch dưới",
                new String[] {"a b c", "matkhau1", "A"}, "Tên đăng nhập chỉ được chứa chữ cái, số và dấu gạch dưới",
                new String[] {"abc", "12345", "A"}, "Mật khẩu phải có ít nhất 6 ký tự",
                new String[] {"abc", "á".repeat(37), "A"}, "Mật khẩu quá dài (tối đa 72 byte)",
                new String[] {"abc", "matkhau1", "   "}, "Vui lòng nhập họ và tên",
                new String[] {"abc", "matkhau1", "Ă".repeat(101)}, "Họ và tên tối đa 100 ký tự",
                new String[] {null, "matkhau1", "A"}, "Vui lòng nhập tên đăng nhập",
                new String[] {"abc", null, "A"}, "Vui lòng nhập mật khẩu");
        for (var e : cases.entrySet()) {
            String[] in = e.getKey();
            AuthResult r = accounts.register(in[0], in[1], in[2]);
            assertFalse(r.success(), String.join("|", String.valueOf(in[0]), String.valueOf(in[1])));
            assertEquals(e.getValue(), r.message());
        }
        assertEquals(0, userCount());
        assertTrue(accounts.register("abc", "á".repeat(36), "Ă".repeat(100)).success(), "72 bytes and 100 chars are allowed");
    }

    @Test
    void pf06WrongPasswordAndUnknownUserGiveTheSameMessage() {
        assertTrue(accounts.register("binh", "matkhau1", "Bình").success());
        AuthResult wrong = accounts.login("binh", "sai-mat-khau");
        AuthResult unknown = accounts.login("khong_co", "matkhau1");
        assertFalse(wrong.success());
        assertFalse(unknown.success());
        assertEquals("Thông tin đăng nhập không đúng", wrong.message());
        assertEquals(wrong.message(), unknown.message());
        assertNull(wrong.username());
        assertFalse(accounts.login("binh", "").success());
        assertFalse(accounts.login(null, null).success());
    }

    @Test
    void changePasswordVerifiesCurrentAndStoresANewBcryptHash() throws Exception {
        assertTrue(accounts.register("cuong", "matkhau1", "Cường").success());
        AuthResult wrong = accounts.changePassword("cuong", "sai-cu", "moi12345");
        assertFalse(wrong.success());
        assertEquals("Mật khẩu hiện tại không đúng", wrong.message());
        assertEquals("Mật khẩu mới phải có ít nhất 6 ký tự", accounts.changePassword("cuong", "matkhau1", "123").message());
        assertEquals("Mật khẩu quá dài (tối đa 72 byte)", accounts.changePassword("cuong", "matkhau1", "á".repeat(37)).message());
        assertTrue(accounts.login("cuong", "matkhau1").success(), "failed changes keep the old password");

        assertTrue(accounts.changePassword("cuong", "matkhau1", "moi12345").success());
        String hash = stored("password_hash", "cuong");
        assertTrue(hash.startsWith("$2") && ENCODER.matches("moi12345", hash));
        assertFalse(accounts.login("cuong", "matkhau1").success());
        assertTrue(accounts.login("cuong", "moi12345").success());
    }

    @Test
    void updateFullNameValidatesAndKeepsVietnamese() throws Exception {
        assertTrue(accounts.register("dung", "matkhau1", "Dũng").success());
        assertEquals("Vui lòng nhập họ và tên", accounts.updateFullName("dung", "  ").message());
        assertEquals("Họ và tên tối đa 100 ký tự", accounts.updateFullName("dung", "Ă".repeat(101)).message());
        assertEquals("Dũng", stored("full_name", "dung"));
        AuthResult ok = accounts.updateFullName("dung", " Nguyễn Văn Dũng ");
        assertTrue(ok.success());
        assertEquals("Nguyễn Văn Dũng", ok.fullName());
        assertEquals("Nguyễn Văn Dũng", stored("full_name", "dung"));
    }
}
