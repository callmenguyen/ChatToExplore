package com.chattoexplore.web.chat;

import com.chattoexplore.protocol.CteClient;
import com.chattoexplore.protocol.Frame;
import com.chattoexplore.protocol.MessageType;
import com.chattoexplore.protocol.ProtocolException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * One chat turn (ChatAgent §3.1): CHAT_SUBMIT with the user's recent history → chat-service; every frame back is
 * turned into a browser event. Only a CHAT_DONE is saved to history. No WebSocket types here, so it is testable alone.
 */
public final class ChatRelay {

    public static final String MSG_UNAVAILABLE = "Chatbot tạm thời không khả dụng";
    private static final Logger LOG = Logger.getLogger(ChatRelay.class.getName());

    private final ChatSettings settings;
    private final ChatHistory history;

    public ChatRelay(ChatSettings settings, ChatHistory history) {
        this.settings = settings;
        this.history = history;
    }

    /** Browser event {type:"history", messages} for a freshly opened chat. */
    public Map<String, Object> historyEvent(String username) {
        try {
            return Map.of("type", "history",
                    "messages", history.recent(username, settings.displayTurns()).stream().map(ChatHistory.Message::toMap).toList());
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "Cannot read chat history", e);
            return error("unavailable", "Không tải được lịch sử trò chuyện");
        }
    }

    /** Runs one question; {@code out} receives status/action events and ends with answer, busy or error. */
    public void ask(String username, String text, Consumer<Map<String, Object>> out) {
        String question = text == null ? "" : text.strip();
        if (question.isEmpty()) {
            out.accept(error("bad_request", "Câu hỏi trống"));
            return;
        }
        if (question.length() > settings.maxQuestionChars()) {
            out.accept(error("bad_request", "Câu hỏi dài quá " + settings.maxQuestionChars() + " ký tự"));
            return;
        }
        List<Map<String, Object>> past;
        try {
            past = history.recent(username, settings.historyTurns()).stream().map(ChatHistory.Message::toMap).toList();
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "Cannot read chat history", e);
            out.accept(error("unavailable", MSG_UNAVAILABLE));
            return;
        }
        Frame submit = new Frame(MessageType.CHAT_SUBMIT, UUID.randomUUID(), Map.of("username", username, "text", question, "history", past));
        try {
            CteClient.stream(settings.host(), settings.port(), submit, settings.maxPayload(), settings.timeout(),
                    frame -> out.accept(toEvent(username, question, frame)));
        } catch (ProtocolException e) {
            LOG.warning("chat-service at " + settings.host() + ":" + settings.port() + " failed: " + e.code() + " " + e.getMessage());
            out.accept(error("unavailable", MSG_UNAVAILABLE));
        }
    }

    private Map<String, Object> toEvent(String username, String question, Frame f) {
        Map<String, Object> p = f.payload();
        return switch (f.type()) {
            case CHAT_EVENT -> {
                Map<String, Object> e = new LinkedHashMap<>(p);
                Object kind = e.remove("event");
                if ("action".equals(kind)) {
                    e.put("action", e.remove("type")); // e.g. scroll_to; "type" names the browser event
                }
                e.put("type", kind);
                yield e;
            }
            case CHAT_DONE -> {
                String markdown = (String) p.get("markdown");
                List<?> sources = p.get("sources") instanceof List<?> l ? l : List.of();
                try {
                    history.saveTurn(username, question, withSources(markdown, sources));
                } catch (SQLException e) {
                    LOG.log(Level.SEVERE, "Answer shown but not saved to chat history", e);
                }
                yield Map.of("type", "answer", "markdown", markdown, "sources", sources);
            }
            case ERROR -> "busy".equals(p.get("code")) ? Map.of("type", "busy")
                    : error(String.valueOf(p.get("code")), String.valueOf(p.get("message")));
            default -> {
                LOG.warning("Unexpected frame from chat-service: " + f.type());
                yield error("internal", MSG_UNAVAILABLE);
            }
        };
    }

    /** What is stored: the answer plus its web sources, so a reloaded history still cites them. */
    static String withSources(String markdown, List<?> sources) {
        List<String> lines = new ArrayList<>();
        for (Object o : sources) {
            if (o instanceof Map<?, ?> m && m.get("url") instanceof String url) {
                lines.add("- " + (m.get("title") instanceof String t ? t : url) + " — " + url);
            }
        }
        return lines.isEmpty() ? markdown : markdown + "\n\nNguồn:\n" + String.join("\n", lines);
    }

    static Map<String, Object> error(String code, String message) {
        return Map.of("type", "error", "code", code, "message", message);
    }
}
