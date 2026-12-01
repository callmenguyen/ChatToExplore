package com.chattoexplore.web.chat;

import static org.junit.jupiter.api.Assertions.*;

import java.net.ServerSocket;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Relay + history on real MySQL (app_rw) and a fake chat-service over CTE1 (ChatAgent §3.1, §4). */
class ChatRelayTest {

    FakeChatService chat;
    ChatHistory history;

    @BeforeEach
    void setUp() throws Exception {
        ChatTestDb.reset();
        chat = new FakeChatService();
        history = new ChatHistory(ChatTestDb.appRw());
    }

    @AfterEach
    void stop() throws Exception {
        chat.close();
    }

    ChatRelay relay(int port, int historyTurns) {
        return new ChatRelay(new ChatSettings("127.0.0.1", port, Duration.ofSeconds(5), FakeChatService.MAX, historyTurns, 50, 100,
                List.of("http://localhost:8080")), history);
    }

    List<Map<String, Object>> ask(ChatRelay r, String user, String text) {
        List<Map<String, Object>> events = new ArrayList<>();
        r.ask(user, text, events::add);
        return events;
    }

    static int rows() throws Exception {
        try (Connection c = ChatTestDb.appRw().getConnection(); Statement s = c.createStatement();
                ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM chat_messages")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Test
    void relaysEventsAndSavesTheTurn() throws Exception {
        List<Map<String, Object>> e = ask(relay(chat.port(), 5), "an", "  Trần Hưng Đạo là ai?  ");
        assertEquals(Map.of("type", "status", "text", "Đang tìm trong dữ liệu…"), e.get(0));
        assertEquals("action", e.get(1).get("type"));
        assertEquals("scroll_to", e.get(1).get("action"));
        assertEquals(42L, e.get(1).get("figureId"));
        assertEquals(1228L, e.get(1).get("anchorYear"));
        assertEquals(Map.of("type", "answer", "markdown", "Trả lời: Trần Hưng Đạo là ai?", "sources", List.of()), e.get(2));
        assertEquals(List.of(new ChatHistory.Message("user", "Trần Hưng Đạo là ai?"), new ChatHistory.Message("assistant", "Trả lời: Trần Hưng Đạo là ai?")),
                history.recent("an", 5));
        assertEquals("an", chat.submits.get(0).get("username"));
    }

    @Test
    void sendsOnlyTheLastTurnsOfThisUserAsHistory() throws Exception {
        ChatRelay r = relay(chat.port(), 2);
        for (String q : List.of("q1", "q2", "q3")) ask(r, "an", q);
        ask(r, "binh", "của Bình");
        ask(r, "an", "q4");
        assertEquals(List.of(Map.of("role", "user", "content", "q2"), Map.of("role", "assistant", "content", "Trả lời: q2"),
                Map.of("role", "user", "content", "q3"), Map.of("role", "assistant", "content", "Trả lời: q3")),
                chat.submits.getLast().get("history"));
    }

    @Test
    void ch15HistoryEventHasOnlyTheOwnersMessages() throws Exception {
        ChatRelay r = relay(chat.port(), 5);
        ask(r, "an", "của An");
        ask(r, "binh", "của Bình");
        Object messages = r.historyEvent("binh").get("messages");
        assertEquals(List.of(Map.of("role", "user", "content", "của Bình"), Map.of("role", "assistant", "content", "Trả lời: của Bình")), messages);
    }

    @Test
    void webSourcesAreKeptInTheSavedAnswer() throws Exception {
        List<Map<String, Object>> e = ask(relay(chat.port(), 5), "an", "web");
        assertEquals(List.of(Map.of("title", "Wikipedia", "url", "https://vi.wikipedia.org/wiki/X")), e.getLast().get("sources"));
        assertEquals("Theo web: X\n\nNguồn:\n- Wikipedia — https://vi.wikipedia.org/wiki/X", history.recent("an", 5).get(1).content());
    }

    @Test
    void ch10Ch11FailuresAreShownAndNothingIsSaved() throws Exception {
        ChatRelay r = relay(chat.port(), 5);
        assertEquals(List.of(Map.of("type", "busy")), ask(r, "an", "bận"));
        assertEquals(List.of(Map.of("type", "error", "code", "unavailable", "message", "Chatbot tạm thời không khả dụng")), ask(r, "an", "hỏng"));
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        assertEquals(List.of(Map.of("type", "error", "code", "unavailable", "message", "Chatbot tạm thời không khả dụng")),
                ask(relay(port, 5), "an", "x"));
        assertEquals(0, rows());
    }

    @Test
    void emptyOrLongQuestionsNeverReachChatService() {
        ChatRelay r = relay(chat.port(), 5);
        assertEquals("bad_request", ask(r, "an", "   ").get(0).get("code"));
        assertEquals("bad_request", ask(r, "an", "x".repeat(101)).get(0).get("code"));
        assertTrue(chat.submits.isEmpty());
    }
}
