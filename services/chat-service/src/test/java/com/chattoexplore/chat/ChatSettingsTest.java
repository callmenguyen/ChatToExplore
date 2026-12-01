package com.chattoexplore.chat;

import static org.junit.jupiter.api.Assertions.*;

import com.chattoexplore.config.Config;
import com.chattoexplore.config.ConfigException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The committed config.json has every key chat-service needs; secrets come only from the environment. */
class ChatSettingsTest {

    static final Path CONFIG = Path.of("../../config/config.json").toAbsolutePath().normalize();

    @Test
    void readsTheCommittedConfigAndResolvesPromptsNextToIt() {
        ChatSettings s = ChatSettings.from(Config.load(CONFIG, Map.of("DB_CHAT_RO_PASSWORD", "pw", "CHAT_DB_HOST", "mysql")), CONFIG.getParent());
        assertEquals("jdbc:mysql://mysql:3306/chattoexplore?characterEncoding=UTF-8&connectionTimeZone=UTC", s.jdbcUrl());
        assertEquals("chat_ro", s.dbUser());
        assertEquals(CONFIG.getParent().getParent().resolve("services/chat-service/prompts"), s.promptsDir());
        assertEquals(Duration.ofSeconds(120), s.llmTimeout());
        assertEquals("none", s.llmReasoningEffort());
        assertFalse(s.toString().contains("pw"));
        Prompts.load(s.promptsDir());
    }

    @Test
    void theDatabasePasswordMustComeFromTheRegistry() {
        ConfigException e = assertThrows(ConfigException.class, () -> ChatSettings.from(Config.load(CONFIG, Map.of()), CONFIG.getParent()));
        assertTrue(e.getMessage().contains("DB_CHAT_RO_PASSWORD"), e.getMessage());
    }

    @Test
    void nonPositiveNumbersAreRejected() {
        ConfigException e = assertThrows(ConfigException.class, () -> ChatSettings.from(
                Config.load(CONFIG, Map.of("DB_CHAT_RO_PASSWORD", "pw", "CHAT_MAX_STEPS", "0")), CONFIG.getParent()));
        assertTrue(e.getMessage().contains("chat.maxSteps"), e.getMessage());
    }
}
