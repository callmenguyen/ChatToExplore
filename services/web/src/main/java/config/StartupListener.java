package config;

import com.chattoexplore.config.Config;
import com.chattoexplore.web.auth.AccountService;
import com.chattoexplore.web.auth.AuthServlets;
import com.chattoexplore.web.auth.AuthSettings;
import com.chattoexplore.web.chat.ChatEndpoint;
import com.chattoexplore.web.chat.ChatEndpointConfigurator;
import com.chattoexplore.web.chat.ChatHistory;
import com.chattoexplore.web.chat.ChatRelay;
import com.chattoexplore.web.chat.ChatSettings;
import com.chattoexplore.web.figures.ApiSettings;
import com.chattoexplore.web.figures.FigureRepository;
import com.chattoexplore.web.figures.FiguresApi;
import com.chattoexplore.web.figures.FiguresServlet;
import com.chattoexplore.web.figures.RedisFigureCache;
import java.time.Clock;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import redis.clients.jedis.JedisPool;
import javax.servlet.ServletContextEvent;
import javax.servlet.ServletContextListener;
import javax.servlet.annotation.WebListener;

/**
 * Loads config at startup and fails fast: a missing or invalid key prints one colored line and exits 1 (ADR 0013).
 * Every key web needs is read here, so nothing can be missing later at request time.
 */
@WebListener
public class StartupListener implements ServletContextListener {

    private JedisPool redis;

    @Override
    public void contextInitialized(ServletContextEvent event) {
        Config.orExit(() -> {
            Config config = Config.fromEnvironment();
            ChatSettings chat = ChatSettings.from(config);
            DbSettings db = DbSettings.from(config);
            RedisSettings redisSettings = RedisSettings.from(config);
            ApiSettings apiSettings = ApiSettings.from(config);
            AuthSettings authSettings = AuthSettings.from(config);
            AppConfig.set(config);
            DatabaseManager.start(db);
            redis = redisSettings.pool();
            FiguresApi api = new FiguresApi(new FigureRepository(DatabaseManager.getInstance().dataSource()),
                    new RedisFigureCache(redis), apiSettings, Clock.systemUTC());
            event.getServletContext().setAttribute(FiguresServlet.API_ATTRIBUTE, api);
            event.getServletContext().setAttribute("timelineChunkSize", config.getInt("timeline.chunkSize"));
            event.getServletContext().setAttribute("searchMaxQueryChars", apiSettings.searchMaxQueryChars());
            event.getServletContext().setSessionTimeout(authSettings.sessionTimeoutMinutes());
            event.getServletContext().setAttribute(AuthServlets.ACCOUNTS_ATTRIBUTE, new AccountService(
                    DatabaseManager.getInstance().dataSource(), new BCryptPasswordEncoder(authSettings.bcryptCost())));
            event.getServletContext().setAttribute(ChatEndpoint.RELAY_ATTRIBUTE,
                    new ChatRelay(chat, new ChatHistory(DatabaseManager.getInstance().dataSource())));
            ChatEndpointConfigurator.allowOrigins(chat.allowedOrigins());
            event.getServletContext().setAttribute("chatMaxQuestionChars", chat.maxQuestionChars());
            return config;
        });
    }

    @Override
    public void contextDestroyed(ServletContextEvent event) {
        if (redis != null) {
            redis.close();
        }
        DatabaseManager.stop();
    }
}
