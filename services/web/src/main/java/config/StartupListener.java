package config;

import com.chattoexplore.config.Config;
import javax.servlet.ServletContextEvent;
import javax.servlet.ServletContextListener;
import javax.servlet.annotation.WebListener;

/**
 * Loads config at startup and fails fast: a missing or invalid key prints one colored line and exits 1 (ADR 0013).
 * Every key web needs is read here, so nothing can be missing later at request time.
 */
@WebListener
public class StartupListener implements ServletContextListener {

    @Override
    public void contextInitialized(ServletContextEvent event) {
        Config.orExit(() -> {
            Config config = Config.fromEnvironment();
            ChatServiceSettings.from(config);
            DbSettings db = DbSettings.from(config);
            AppConfig.set(config);
            DatabaseManager.start(db);
            return config;
        });
    }

    @Override
    public void contextDestroyed(ServletContextEvent event) {
        DatabaseManager.stop();
    }
}
