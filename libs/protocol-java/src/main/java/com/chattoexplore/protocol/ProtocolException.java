package com.chattoexplore.protocol;

import java.util.UUID;

/** Exception raised for CTE1 protocol, framing, and transport errors. */
public class ProtocolException extends RuntimeException {

    private final String code;
    private final UUID requestId;

    public ProtocolException(String code, String message) {
        this(code, message, null, null);
    }

    public ProtocolException(String code, String message, Throwable cause) {
        this(code, message, null, cause);
    }

    ProtocolException(String code, String message, UUID requestId) {
        this(code, message, requestId, null);
    }

    ProtocolException(String code, String message, UUID requestId, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.requestId = requestId;
    }

    public String code() {
        return code;
    }

    UUID requestId() {
        return requestId;
    }
}
