package com.chattoexplore.web.chat;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.catalina.Context;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.websocket.server.WsSci;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** /ws/chat on a real embedded Tomcat 9 (CH-02, PF-08, CH-14, CH-15). */
class ChatEndpointTest {

    static final String ORIGIN = "http://localhost:8080";
    static final ObjectMapper JSON = new ObjectMapper();
    static Tomcat tomcat;
    static FakeChatService chat;
    static int port;
    final HttpClient http = HttpClient.newHttpClient();

    /** Test-only stand-in for the login servlet: puts ?u= into the session like AuthServlets does. */
    public static class TestLogin extends HttpServlet {
        @Override
        protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
            req.getSession(true).setAttribute("username", req.getParameter("u"));
        }
    }

    @BeforeAll
    static void start() throws Exception {
        chat = new FakeChatService();
        Path base = Files.createTempDirectory("tomcat");
        tomcat = new Tomcat();
        tomcat.setBaseDir(base.toString());
        tomcat.setPort(0);
        Context ctx = tomcat.addContext("", base.toString());
        ctx.addServletContainerInitializer(new WsSci(), Set.of(ChatEndpoint.class));
        Tomcat.addServlet(ctx, "login", new TestLogin());
        ctx.addServletMappingDecoded("/login", "login");
        Tomcat.addServlet(ctx, "default", new org.apache.catalina.servlets.DefaultServlet()); // WsFilter runs only on mapped URLs
        ctx.addServletMappingDecoded("/", "default");
        tomcat.getConnector();
        tomcat.start();
        port = tomcat.getConnector().getLocalPort();
        ctx.getServletContext().setAttribute(ChatEndpoint.RELAY_ATTRIBUTE, new ChatRelay(new ChatSettings("127.0.0.1", chat.port(),
                Duration.ofSeconds(5), FakeChatService.MAX, 5, 50, 100, List.of(ORIGIN)), new ChatHistory(ChatTestDb.appRw())));
        ChatEndpointConfigurator.allowOrigins(List.of(ORIGIN));
    }

    @AfterAll
    static void stop() throws Exception {
        tomcat.stop();
        tomcat.destroy();
        chat.close();
    }

    @BeforeEach
    void clean() throws Exception {
        ChatTestDb.reset();
    }

    String login(String user) throws Exception {
        HttpResponse<Void> r = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/login?u=" + user)).build(),
                HttpResponse.BodyHandlers.discarding());
        return r.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
    }

    /** Collects text messages and the close code of one WebSocket. */
    static final class Client implements WebSocket.Listener {
        final LinkedBlockingQueue<Map<String, Object>> messages = new LinkedBlockingQueue<>();
        final CompletableFuture<Integer> closed = new CompletableFuture<>();
        private final StringBuilder part = new StringBuilder();

        @Override
        @SuppressWarnings("unchecked")
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            part.append(data);
            if (last) {
                try {
                    messages.add(JSON.readValue(part.toString(), Map.class));
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                part.setLength(0);
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
            closed.complete(statusCode);
            return null;
        }

        Map<String, Object> next() throws InterruptedException {
            Map<String, Object> m = messages.poll(5, TimeUnit.SECONDS);
            assertNotNull(m, "no message within 5 s");
            return m;
        }
    }

    WebSocket open(Client client, String cookie, String origin) throws Exception {
        WebSocket.Builder b = http.newWebSocketBuilder();
        if (cookie != null) b.header("Cookie", cookie);
        if (origin != null) b.header("Origin", origin);
        return b.buildAsync(URI.create("ws://localhost:" + port + "/ws/chat"), client).get(5, TimeUnit.SECONDS);
    }

    static void send(WebSocket ws, Map<String, Object> msg) throws Exception {
        ws.sendText(JSON.writeValueAsString(msg), true).get(5, TimeUnit.SECONDS);
    }

    @Test
    void ch02HandshakeWithoutSessionIsClosed4401() throws Exception {
        Client c = new Client();
        open(c, null, ORIGIN);
        assertEquals(4401, c.closed.get(5, TimeUnit.SECONDS));
        assertTrue(c.messages.isEmpty());
    }

    @Test
    void pf08ForeignOrMissingOriginIsRejected() throws Exception {
        String cookie = login("an");
        for (String origin : new String[] {"http://evil.example", null}) {
            ExecutionException e = assertThrows(ExecutionException.class, () -> open(new Client(), cookie, origin));
            WebSocketHandshakeException h = assertInstanceOf(WebSocketHandshakeException.class, e.getCause());
            assertEquals(403, h.getResponse().statusCode());
        }
    }

    @Test
    void ch14Ch15AskThenReloadShowsOnlyMyHistory() throws Exception {
        Client an = new Client();
        WebSocket ws = open(an, login("an"), ORIGIN);
        assertEquals(Map.of("type", "history", "messages", List.of()), an.next());
        send(ws, Map.of("type", "ask", "text", "Trần Hưng Đạo là ai?"));
        assertEquals(Map.of("type", "status", "text", "Đang tìm trong dữ liệu…"), an.next());
        assertEquals(Map.of("type", "action", "action", "scroll_to", "figureId", 42, "anchorYear", 1228), an.next());
        assertEquals("Trả lời: Trần Hưng Đạo là ai?", an.next().get("markdown"));
        ws.sendClose(WebSocket.NORMAL_CLOSURE, "").get(5, TimeUnit.SECONDS);

        Client again = new Client();
        open(again, login("an"), ORIGIN);
        assertEquals(List.of(Map.of("role", "user", "content", "Trần Hưng Đạo là ai?"),
                Map.of("role", "assistant", "content", "Trả lời: Trần Hưng Đạo là ai?")), again.next().get("messages"));

        Client binh = new Client();
        open(binh, login("binh"), ORIGIN);
        assertEquals(Map.of("type", "history", "messages", List.of()), binh.next());
    }

    @Test
    void badMessagesGetAnErrorAndTheSocketStaysUsable() throws Exception {
        Client an = new Client();
        WebSocket ws = open(an, login("an"), ORIGIN);
        an.next();
        ws.sendText("not json", true).get(5, TimeUnit.SECONDS);
        assertEquals("bad_request", an.next().get("code"));
        send(ws, Map.of("type", "delete"));
        assertEquals("bad_request", an.next().get("code"));
        send(ws, Map.of("type", "ask", "text", "bận"));
        assertEquals(Map.of("type", "busy"), an.next());
    }
}
