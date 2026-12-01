package com.chattoexplore.chat;

import com.chattoexplore.config.Config;
import com.chattoexplore.protocol.CteClient;
import com.chattoexplore.protocol.Frame;
import com.chattoexplore.protocol.MessageType;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/** Docker healthcheck: CTE1 PING to 127.0.0.1:chat.port; needs no secret. */
public final class Healthcheck {

    private Healthcheck() {}

    public static void main(String[] args) {
        Config c = Config.orExit(Config::fromEnvironment);
        int port = Config.orExit(() -> c.getInt("chat.port"));
        int max = Config.orExit(() -> c.getInt("protocol.maxPayloadBytes"));
        try {
            Frame r = CteClient.request("127.0.0.1", port, new Frame(MessageType.PING, UUID.randomUUID(), Map.of()), max, Duration.ofSeconds(5));
            System.exit(r.type() == MessageType.PONG ? 0 : 1);
        } catch (RuntimeException e) {
            System.err.println("Healthcheck failed: " + e.getMessage());
            System.exit(1);
        }
    }
}
