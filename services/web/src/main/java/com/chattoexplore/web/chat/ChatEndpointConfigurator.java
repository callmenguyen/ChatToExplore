package com.chattoexplore.web.chat;

import java.util.List;
import javax.servlet.http.HttpSession;
import javax.websocket.HandshakeResponse;
import javax.websocket.server.HandshakeRequest;
import javax.websocket.server.ServerEndpointConfig;

/**
 * Handshake rules (Platform §4, ChatAgent §4): the Origin must be in web.allowedOrigins (else the handshake is
 * refused, PF-08), and the username of the HTTP session is handed to the endpoint (none → closed 4401, CH-02).
 */
public class ChatEndpointConfigurator extends ServerEndpointConfig.Configurator {

    static final String USERNAME = "chat.username";
    static final String RELAY = "chat.relay";

    private static volatile List<String> allowedOrigins = List.of();

    /** Called once at startup by StartupListener, before any handshake can arrive. */
    public static void allowOrigins(List<String> origins) {
        allowedOrigins = List.copyOf(origins);
    }

    @Override
    public boolean checkOrigin(String origin) {
        return origin != null && allowedOrigins.contains(origin);
    }

    @Override
    public void modifyHandshake(ServerEndpointConfig config, HandshakeRequest request, HandshakeResponse response) {
        config.getUserProperties().remove(USERNAME);
        config.getUserProperties().remove(RELAY);
        if (request.getHttpSession() instanceof HttpSession session) {
            try {
                if (session.getAttribute("username") instanceof String user) {
                    config.getUserProperties().put(USERNAME, user);
                    config.getUserProperties().put(RELAY, session.getServletContext().getAttribute(ChatEndpoint.RELAY_ATTRIBUTE));
                }
            } catch (IllegalStateException invalidated) {
                // logged out between the request and now: treated as no session
            }
        }
    }
}
