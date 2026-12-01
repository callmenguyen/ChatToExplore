package com.chattoexplore.web.chat;

import com.chattoexplore.config.Config;
import com.chattoexplore.config.ConfigException;
import java.time.Duration;
import java.util.List;

/** How web relays chat (ChatAgent §3.1, Platform §4); every value from config.json + environment (ADR 0013). */
public record ChatSettings(String host, int port, Duration timeout, int maxPayload, int historyTurns, int displayTurns,
        int maxQuestionChars, List<String> allowedOrigins) {

    public static ChatSettings from(Config c) {
        List<String> origins = c.getStringList("web.allowedOrigins");
        if (origins.isEmpty()) {
            throw new ConfigException("Invalid config: web.allowedOrigins (list at least one origin, set it in config.json)",
                    "web.allowedOrigins", "config.json");
        }
        double seconds = c.getDouble("web.chatService.timeoutSeconds");
        if (seconds <= 0) {
            throw new ConfigException("Invalid config: web.chatService.timeoutSeconds (expected positive seconds, set it in config.json)",
                    "web.chatService.timeoutSeconds", "config.json");
        }
        return new ChatSettings(c.getString("web.chatService.host"), c.getInt("web.chatService.port"),
                Duration.ofMillis((long) (seconds * 1000)), c.getInt("protocol.maxPayloadBytes"), c.getInt("chat.historyTurns"),
                c.getInt("web.chat.displayTurns"), c.getInt("chat.maxQuestionChars"), List.copyOf(origins));
    }
}
