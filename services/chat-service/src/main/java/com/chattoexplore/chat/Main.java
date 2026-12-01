package com.chattoexplore.chat;

import com.chattoexplore.config.Config;
import com.chattoexplore.protocol.CteServer;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.logging.Logger;

/** chat-service entrypoint: wire config, prompts, MySQL (chat_ro), clients, agent, queue and the CTE1 server. */
public final class Main {

    private static final Logger LOG = Logger.getLogger(Main.class.getName());

    private Main() {}

    public static void main(String[] args) throws Exception {
        System.setProperty("java.util.logging.SimpleFormatter.format", "chat-service %4$s %5$s%6$s%n");
        ChatSettings s = Config.orExit(() -> {
            Config config = Config.fromEnvironment();
            Path configDir = Path.of(System.getenv(Config.CONFIG_FILE_VARIABLE)).toAbsolutePath().getParent();
            return ChatSettings.from(config, configDir);
        });
        Prompts prompts;
        try {
            prompts = Prompts.load(s.promptsDir());
        } catch (IllegalStateException e) {
            fail(e.getMessage());
            return;
        }

        HikariConfig hc = new HikariConfig();
        hc.setDriverClassName("com.mysql.cj.jdbc.Driver");
        hc.setJdbcUrl(s.jdbcUrl());
        hc.setUsername(s.dbUser());
        hc.setPassword(s.dbPassword());
        hc.setMaximumPoolSize(s.dbPoolSize());
        hc.setPoolName("chat-ro");
        HikariDataSource db;
        try {
            db = new HikariDataSource(hc);
        } catch (RuntimeException e) {
            fail("Cannot connect to MySQL as " + s.dbUser() + " at " + s.jdbcUrl() + " (" + e.getMessage() + ")");
            return;
        }

        RegistryClient registry = new RegistryClient(s.registryHost(), s.registryPort(), s.registryTimeout(), s.maxPayload());
        FigureIndex figures = new FigureIndex(db,
                new EmbeddingClient(s.embeddingHost(), s.embeddingPort(), s.embeddingTimeout(), s.maxPayload(), s.embeddingModel()),
                s.searchTopK(), s.searchCandidates(), s.rrfK(), s.figureDetailMaxChars());
        Agent agent = new Agent(prompts,
                new OpenAiCompatibleLlm(registry, s.llmModel(), s.llmTemperature(), s.llmMaxTokens(), s.llmReasoningEffort(), s.llmTimeout()),
                figures, new SearchServiceClient(s.searchHost(), s.searchPort(), s.searchTimeout(), s.maxPayload()),
                s.maxSteps(), s.ragMinScore());
        ChatService service = new ChatService(agent::run, s.queueCapacity(), s.historyTurns(), s.maxQuestionChars()).start();
        CteServer server = CteServer.start(s.host(), s.port(), s.maxPayload(), service);
        LOG.info("Listening on " + s.host() + ":" + server.port() + " (" + s + ", prompts " + s.promptsDir()
                + "; LLM_BASE_URL and LLM_API_KEY are read from secret-registry-service per call)");

        CountDownLatch stopped = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOG.info("Shutting down");
            try {
                server.close();
            } catch (Exception ignored) {
            }
            service.close();
            db.close();
            stopped.countDown();
        }));
        stopped.await();
    }

    private static void fail(String message) {
        System.err.println("\u001b[31m" + message + "\u001b[0m");
        System.exit(1);
    }
}
