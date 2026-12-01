package com.chattoexplore.config;

/** Thrown when configuration is missing, malformed, or has the wrong type. */
public final class ConfigException extends RuntimeException {

    private final String key;
    private final String file;

    public ConfigException(String message, String key, String file) {
        super(message);
        this.key = key;
        this.file = file;
    }

    public ConfigException(String message, String key, String file, Throwable cause) {
        super(message, cause);
        this.key = key;
        this.file = file;
    }

    public String key() {
        return key;
    }

    public String file() {
        return file;
    }
}
