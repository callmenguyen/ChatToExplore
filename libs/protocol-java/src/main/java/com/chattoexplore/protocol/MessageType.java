package com.chattoexplore.protocol;

/** CTE1 message types (docs/protocol.md §2). */
public enum MessageType {
    PING(0x01),
    PONG(0x02),
    ERROR(0x0F),
    CHAT_SUBMIT(0x10),
    CHAT_EVENT(0x11),
    CHAT_DONE(0x12),
    SEARCH_REQ(0x20),
    SEARCH_RES(0x21),
    EMBED_REQ(0x30),
    EMBED_RES(0x31),
    REGISTRY_GET(0x40),
    REGISTRY_VALUE(0x41);

    private final int code;

    MessageType(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public static MessageType fromCode(int code) throws ProtocolException {
        for (MessageType t : values()) {
            if (t.code == code) {
                return t;
            }
        }
        throw new ProtocolException("unknown_type", "Unknown message type: " + code);
    }
}
