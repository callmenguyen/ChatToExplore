package com.chattoexplore.web.auth;

/** Outcome of a register or login attempt. {@code message} is UI text (Vietnamese). */
public record AuthResult(boolean success, String message, String username, String fullName) {

    static AuthResult fail(String message) {
        return new AuthResult(false, message, null, null);
    }
}
