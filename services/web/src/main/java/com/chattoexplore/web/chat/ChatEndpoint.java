package com.chattoexplore.web.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import javax.websocket.CloseReason;
import javax.websocket.EndpointConfig;
import javax.websocket.OnClose;
import javax.websocket.OnMessage;
import javax.websocket.OnOpen;
import javax.websocket.Session;
import javax.websocket.server.ServerEndpoint;

/**
 * /ws/chat (ChatAgent §3.1, §5): browser sends {type:"ask", text}; server sends history, status, action, answer,
 * busy and error events as JSON. One question at a time per connection; chat-service enforces it per user.
 */
@ServerEndpoint(value = "/ws/chat", configurator = ChatEndpointConfigurator.class)
public class ChatEndpoint {

    public static final String RELAY_ATTRIBUTE = ChatRelay.class.getName();
    public static final int CLOSE_LOGIN_REQUIRED = 4401;
    private static final Logger LOG = Logger.getLogger(ChatEndpoint.class.getName());
    private static final ObjectMapper JSON = new ObjectMapper();

    private String username;
    private ChatRelay relay;
    private final AtomicBoolean pending = new AtomicBoolean();

    @OnOpen
    public void open(Session session, EndpointConfig config) throws IOException {
        username = (String) config.getUserProperties().remove(ChatEndpointConfigurator.USERNAME);
        relay = (ChatRelay) config.getUserProperties().remove(ChatEndpointConfigurator.RELAY);
        if (username == null || relay == null) {
            session.close(new CloseReason(CloseReason.CloseCodes.getCloseCode(CLOSE_LOGIN_REQUIRED), "login required"));
            return;
        }
        session.setMaxTextMessageBufferSize(64 * 1024);
        send(session, relay.historyEvent(username));
    }

    @OnMessage
    public void message(Session session, String text) {
        String question;
        try {
            JsonNode msg = JSON.readTree(text);
            if (!"ask".equals(msg.path("type").asText()) || !msg.path("text").isTextual()) {
                send(session, ChatRelay.error("bad_request", "Tin nhắn không hợp lệ"));
                return;
            }
            question = msg.path("text").asText();
        } catch (IOException e) {
            send(session, ChatRelay.error("bad_request", "Tin nhắn không hợp lệ"));
            return;
        }
        if (!pending.compareAndSet(false, true)) {
            send(session, ChatRelay.error("in_flight", "Bạn đang có một câu hỏi chưa trả lời xong"));
            return;
        }
        Thread.ofVirtual().name("chat-relay-" + username).start(() -> {
            try {
                relay.ask(username, question, event -> send(session, event));
            } finally {
                pending.set(false);
            }
        });
    }

    @OnClose
    public void close(Session session, CloseReason reason) {
        // a running question finishes in chat-service; its events are dropped and a CHAT_DONE is still saved
    }

    private static void send(Session session, Map<String, Object> event) {
        if (!session.isOpen()) return;
        try {
            String json = JSON.writeValueAsString(event);
            synchronized (session) {
                session.getBasicRemote().sendText(json);
            }
        } catch (IOException | IllegalStateException e) {
            LOG.fine("Chat client gone: " + e.getMessage());
        }
    }
}
