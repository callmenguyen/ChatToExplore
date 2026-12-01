package com.chattoexplore.chat;

import com.chattoexplore.config.Config;
import com.chattoexplore.config.ConfigException;
import java.nio.file.Path;
import java.time.Duration;

/** Every chat-service setting from config.json + environment (ADR 0013); no defaults in code. */
public record ChatSettings(
        String host, int port, int maxPayload,
        int queueCapacity, int maxSteps, int historyTurns, int maxQuestionChars,
        int searchTopK, int searchCandidates, int rrfK, double ragMinScore, int figureDetailMaxChars,
        Path promptsDir,
        String jdbcUrl, String dbUser, String dbPassword, int dbPoolSize,
        String embeddingHost, int embeddingPort, Duration embeddingTimeout, String embeddingModel,
        String searchHost, int searchPort, Duration searchTimeout,
        String registryHost, int registryPort, Duration registryTimeout,
        String llmModel, double llmTemperature, int llmMaxTokens, String llmReasoningEffort, Duration llmTimeout) {

    /** configDir: directory of config.json; relative paths (chat.promptsDir) are resolved against it. */
    public static ChatSettings from(Config c, Path configDir) {
        String jdbc = "jdbc:mysql://" + c.getString("chat.db.host") + ":" + positive(c, "chat.db.port") + "/"
                + c.getString("chat.db.name") + "?characterEncoding=UTF-8&connectionTimeZone=UTC";
        return new ChatSettings(
                c.getString("chat.host"), positive(c, "chat.port"), positive(c, "protocol.maxPayloadBytes"),
                positive(c, "chat.queueCapacity"), positive(c, "chat.maxSteps"), positive(c, "chat.historyTurns"),
                positive(c, "chat.maxQuestionChars"),
                positive(c, "chat.searchTopK"), positive(c, "chat.searchCandidates"), positive(c, "chat.rrfK"),
                c.getDouble("chat.ragMinScore"), positive(c, "chat.figureDetailMaxChars"),
                configDir.resolve(c.getString("chat.promptsDir")).normalize(),
                jdbc, c.getString("chat.db.user"), c.secret("DB_CHAT_RO_PASSWORD"), positive(c, "chat.db.pool.maxSize"),
                c.getString("chat.embedding.host"), positive(c, "embedding.port"), seconds(c, "chat.embedding.timeoutSeconds"),
                c.getString("embedding.model"),
                c.getString("chat.search.host"), positive(c, "search.port"), seconds(c, "chat.search.timeoutSeconds"),
                c.getString("secretRegistry.host"), positive(c, "secretRegistry.port"), seconds(c, "secretRegistry.timeoutSeconds"),
                c.getString("llm.model"), c.getDouble("llm.temperature"), positive(c, "llm.maxTokens"),
                c.getString("llm.reasoningEffort"), seconds(c, "llm.timeoutSeconds"));
    }

    private static int positive(Config c, String key) {
        int v = c.getInt(key);
        if (v <= 0) {
            throw new ConfigException("Invalid config: " + key + " (expected positive int, set it in config.json)", key, "config.json");
        }
        return v;
    }

    private static Duration seconds(Config c, String key) {
        double v = c.getDouble(key);
        if (v <= 0) {
            throw new ConfigException("Invalid config: " + key + " (expected positive seconds, set it in config.json)", key, "config.json");
        }
        return Duration.ofMillis((long) (v * 1000));
    }

    /** Never print the password. */
    @Override
    public String toString() {
        return "ChatSettings[" + host + ":" + port + ", db=" + jdbcUrl + " as " + dbUser + ", llm=" + llmModel + "]";
    }
}
