package com.chattoexplore.web.chat;

import com.chattoexplore.protocol.CteServer;
import com.chattoexplore.protocol.Frame;
import com.chattoexplore.protocol.MessageType;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test double for chat-service over real CTE1: the question text picks the scripted reply. */
final class FakeChatService implements AutoCloseable {

    static final int MAX = 1 << 20;
    final List<Map<String, Object>> submits = new CopyOnWriteArrayList<>();
    final CteServer server;

    FakeChatService() throws Exception {
        server = CteServer.start("127.0.0.1", 0, MAX, (f, send) -> {
            submits.add(f.payload());
            String text = (String) f.payload().get("text");
            switch (text) {
                case "bận" -> send.accept(new Frame(MessageType.ERROR, f.requestId(), Map.of("code", "busy", "message", "Hệ thống đang bận, vui lòng thử lại")));
                case "hỏng" -> send.accept(new Frame(MessageType.ERROR, f.requestId(), Map.of("code", "unavailable", "message", "Chatbot tạm thời không khả dụng")));
                case "web" -> send.accept(new Frame(MessageType.CHAT_DONE, f.requestId(), Map.of("markdown", "Theo web: X",
                        "sources", List.of(Map.of("title", "Wikipedia", "url", "https://vi.wikipedia.org/wiki/X")))));
                default -> {
                    send.accept(new Frame(MessageType.CHAT_EVENT, f.requestId(), Map.of("event", "status", "text", "Đang tìm trong dữ liệu…")));
                    java.util.HashMap<String, Object> action = new java.util.HashMap<>();
                    action.put("event", "action");
                    action.put("type", "scroll_to");
                    action.put("figureId", 42L);
                    action.put("anchorYear", 1228L);
                    send.accept(new Frame(MessageType.CHAT_EVENT, f.requestId(), action));
                    send.accept(new Frame(MessageType.CHAT_DONE, f.requestId(), Map.of("markdown", "Trả lời: " + text, "sources", List.of())));
                }
            }
        });
    }

    int port() {
        return server.port();
    }

    @Override
    public void close() throws Exception {
        server.close();
    }
}
