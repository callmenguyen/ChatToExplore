package com.chattoexplore.web.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;

/** Form posts must be decoded as UTF-8 before any parameter is read (Vietnamese names were double-encoded). */
class Utf8FilterTest {

    @SuppressWarnings("unchecked")
    static <T> T recorder(Class<T> type, List<String> calls, String currentEncoding) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (p, m, args) -> {
            calls.add(m.getName() + (args == null ? "" : "(" + args[0] + ")"));
            return "getCharacterEncoding".equals(m.getName()) ? currentEncoding : null;
        });
    }

    @Test
    void setsUtf8OnRequestAndResponseBeforeTheChain() throws Exception {
        List<String> calls = new ArrayList<>();
        HttpServletRequest req = recorder(HttpServletRequest.class, calls, null);
        HttpServletResponse resp = recorder(HttpServletResponse.class, calls, null);
        List<String> atChain = new ArrayList<>();
        new Utf8Filter().doFilter(req, resp, (ServletRequest r, ServletResponse s) -> atChain.addAll(calls));
        assertTrue(atChain.contains("setCharacterEncoding(UTF-8)"), atChain.toString());
        assertEquals(2, atChain.stream().filter("setCharacterEncoding(UTF-8)"::equals).count(), "request and response");
    }

    @Test
    void keepsAnEncodingTheClientDeclared() throws Exception {
        List<String> calls = new ArrayList<>();
        HttpServletRequest req = recorder(HttpServletRequest.class, calls, "UTF-16");
        new Utf8Filter().doFilter(req, recorder(HttpServletResponse.class, new ArrayList<>(), null), (r, s) -> { });
        assertTrue(calls.stream().noneMatch(c -> c.startsWith("setCharacterEncoding")), calls.toString());
    }
}
