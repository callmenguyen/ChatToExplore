package com.chattoexplore.protocol;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** A single CTE1 protocol frame. */
public record Frame(MessageType type, UUID requestId, Map<String, Object> payload) {
    public Frame {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(payload, "payload");
    }
}
