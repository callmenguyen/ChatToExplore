package com.chattoexplore.web.auth;

import com.chattoexplore.config.Config;

/** Account settings from config.json (no defaults in code). */
public record AuthSettings(int bcryptCost, int sessionTimeoutMinutes) {

    public static AuthSettings from(Config config) {
        return new AuthSettings(config.getInt("web.auth.bcryptCost"), config.getInt("web.session.timeoutMinutes"));
    }
}
