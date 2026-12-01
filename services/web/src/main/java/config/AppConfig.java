package config;

import com.chattoexplore.config.Config;

/** Process-wide configuration for web, loaded once by {@link StartupListener}. */
public final class AppConfig {

    private static volatile Config config;

    private AppConfig() {
    }

    static void set(Config loaded) {
        config = loaded;
    }

    public static Config get() {
        Config current = config;
        if (current == null) {
            throw new IllegalStateException("AppConfig not loaded (StartupListener did not run)");
        }
        return current;
    }
}
