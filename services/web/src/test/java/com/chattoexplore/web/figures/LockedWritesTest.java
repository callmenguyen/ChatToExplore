package com.chattoexplore.web.figures;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** FD-10: every figure write endpoint returns 403 feature_locked for everyone, logged in or not. */
class LockedWritesTest {

    record Captured(Map<String, Object> calls, StringWriter body) {
        int status() { return (Integer) calls.get("setStatus"); }
    }

    static HttpServletRequest request(String method, boolean loggedIn) {
        return (HttpServletRequest) Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(),
                new Class<?>[] {HttpServletRequest.class}, (p, m, args) -> switch (m.getName()) {
                    case "getMethod" -> method;
                    case "getPathInfo" -> "/figures";
                    case "getProtocol" -> "HTTP/1.1";
                    case "getRemoteUser" -> loggedIn ? "user1" : null;
                    default -> null;
                });
    }

    static HttpServletResponse response(Captured c) {
        PrintWriter writer = new PrintWriter(c.body());
        return (HttpServletResponse) Proxy.newProxyInstance(HttpServletResponse.class.getClassLoader(),
                new Class<?>[] {HttpServletResponse.class}, (p, m, args) -> {
                    if ("getWriter".equals(m.getName())) return writer;
                    if (args != null && args.length > 0) c.calls().put(m.getName(), args[0]);
                    return null;
                });
    }

    static void assertLocked(Captured c) throws Exception {
        assertEquals(403, c.status());
        assertEquals("application/json", c.calls().get("setContentType"));
        JsonNode body = new ObjectMapper().readTree(c.body().toString());
        assertEquals("feature_locked", body.get("error").asText());
        assertEquals("Tính năng đang tạm khóa", body.get("message").asText());
    }

    @Test
    void legacyFigureAndUploadPathsAreMappedToTheLockedServlet() {
        assertArrayEquals(new String[] {"/figure", "/upload-image"},
                LockedFigureWritesServlet.class.getAnnotation(WebServlet.class).value());
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST", "PUT", "DELETE", "PATCH"})
    void legacyPathsAreLockedForEveryMethodAndUser(String method) throws Exception {
        for (boolean loggedIn : new boolean[] {false, true}) {
            Captured c = new Captured(new HashMap<>(), new StringWriter());
            new LockedFigureWritesServlet().service(request(method, loggedIn), response(c));
            assertLocked(c);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "DELETE"})
    void readApiRefusesWritesWithFeatureLocked(String method) throws Exception {
        Captured c = new Captured(new HashMap<>(), new StringWriter());
        // no init(): a locked write must not need the API (and so cannot touch the database)
        new FiguresServlet().service(request(method, true), response(c));
        assertLocked(c);
    }
}
