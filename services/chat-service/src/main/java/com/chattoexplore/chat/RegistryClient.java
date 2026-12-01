package com.chattoexplore.chat;

import com.chattoexplore.protocol.CteClient;
import com.chattoexplore.protocol.Frame;
import com.chattoexplore.protocol.MessageType;
import com.chattoexplore.protocol.ProtocolException;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Client for secret-registry-service (ADR 0018): REGISTRY_GET → the current value, or empty when never set. */
public final class RegistryClient {

    /** The value cannot be obtained (unreachable, refused, other error); the message never contains a value. */
    public static final class Unavailable extends Exception {
        public Unavailable(String message) {
            super(message);
        }
    }

    private final String host;
    private final int port;
    private final Duration timeout;
    private final int maxPayload;

    public RegistryClient(String host, int port, Duration timeout, int maxPayload) {
        this.host = host;
        this.port = port;
        this.timeout = timeout;
        this.maxPayload = maxPayload;
    }

    public Optional<String> get(String key) throws Unavailable {
        Frame reply;
        try {
            reply = CteClient.request(host, port, new Frame(MessageType.REGISTRY_GET, UUID.randomUUID(), Map.of("key", key)), maxPayload, timeout);
        } catch (ProtocolException e) {
            throw new Unavailable("secret-registry-service unreachable at " + host + ":" + port + " (" + e.code() + ")");
        }
        if (reply.type() == MessageType.ERROR) {
            Object code = reply.payload().get("code");
            if ("forbidden".equals(code)) {
                throw new Unavailable("secret-registry-service refused " + key
                        + " for this service (add it to readers in config.json secretRegistry.keys." + key + ")");
            }
            throw new Unavailable("secret-registry-service: " + code + ": " + reply.payload().get("message"));
        }
        if (reply.type() != MessageType.REGISTRY_VALUE || !key.equals(reply.payload().get("key"))) {
            throw new Unavailable("secret-registry-service: unexpected reply " + reply.type() + " for " + key);
        }
        return reply.payload().get("value") instanceof String s ? Optional.of(s) : Optional.empty();
    }

    /** The value, or Unavailable naming the command that sets it. */
    public String require(String key) throws Unavailable {
        return get(key).orElseThrow(() -> new Unavailable(
                key + " is not set in secret-registry-service (set it: scripts/registry.sh set " + key + ")"));
    }
}
