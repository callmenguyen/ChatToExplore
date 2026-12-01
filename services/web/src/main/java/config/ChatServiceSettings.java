package config;

import com.chattoexplore.config.Config;

/** Where web reaches the chat backend (legacy executor until #26 replaces it with chat-service). */
public record ChatServiceSettings(String host, int port) {

    public static ChatServiceSettings from(Config config) {
        return new ChatServiceSettings(config.getString("web.chatService.host"), config.getInt("web.chatService.port"));
    }
}
