package com.chattoexplore.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Typed, fail-fast configuration reader backed by config.json and environment (ADR 0013). */
public final class Config {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern CAMEL_ACRONYM = Pattern.compile("([A-Z]+)([A-Z][a-z])");
    private static final Pattern CAMEL_BOUNDARY = Pattern.compile("([a-z0-9])([A-Z])");

    private final JsonNode root;
    private final Map<String, String> env;
    private final String fileName;

    private Config(JsonNode root, Map<String, String> env, String fileName) {
        this.root = root;
        this.env = Map.copyOf(env);
        this.fileName = fileName;
    }

    /** Name of the environment variable that holds the path to config.json. */
    public static final String CONFIG_FILE_VARIABLE = "CONFIG_FILE";

    /** Loads the file named by {@code CONFIG_FILE} from the process environment. */
    public static Config fromEnvironment() {
        return fromEnvironment(System.getenv());
    }

    /** Loads the file named by {@code CONFIG_FILE} in {@code env}; {@code env} also supplies the overrides. */
    public static Config fromEnvironment(Map<String, String> env) {
        Objects.requireNonNull(env, "env");
        String path = env.get(CONFIG_FILE_VARIABLE);
        if (path == null || path.isBlank()) {
            throw new ConfigException("Missing config: " + CONFIG_FILE_VARIABLE + " (set it in the environment: path to config.json)",
                    CONFIG_FILE_VARIABLE, "environment");
        }
        return load(Path.of(path), env);
    }

    public static Config load(Path path, Map<String, String> env) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(env, "env");
        Path namePart = path.getFileName();
        String fileName = namePart != null ? namePart.toString() : path.toString();

        if (!Files.exists(path)) {
            throw new ConfigException("Missing config file: " + path, "", fileName);
        }
        if (Files.isDirectory(path)) {
            throw new ConfigException("Invalid config file: " + path + " (path is a directory)", "", fileName);
        }

        JsonNode root;
        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            root = MAPPER.readTree(raw);
        } catch (IOException e) {
            String reason = e.getMessage() != null ? e.getMessage().replace('\r', ' ').replace('\n', ' ') : "read error";
            throw new ConfigException("Invalid config file: " + path + " (" + reason + ")", "", fileName, e);
        }

        if (root == null || !root.isObject()) {
            throw new ConfigException("Invalid config file: " + path + " (expected JSON object at root)", "", fileName);
        }
        return new Config(root, env, fileName);
    }

    public static String envName(String key) {
        Objects.requireNonNull(key, "key");
        String[] segments = key.split("\\.", -1);
        String[] converted = new String[segments.length];
        for (int i = 0; i < segments.length; i++) {
            String s = CAMEL_ACRONYM.matcher(segments[i]).replaceAll("$1_$2");
            s = CAMEL_BOUNDARY.matcher(s).replaceAll("$1_$2");
            converted[i] = s.toUpperCase(Locale.ROOT);
        }
        return String.join("_", converted);
    }

    public static <T> T orExit(Supplier<T> supplier) {
        try {
            return supplier.get();
        } catch (ConfigException e) {
            System.err.println("\u001b[31m" + e.getMessage() + "\u001b[0m");
            System.exit(1);
            throw e;
        }
    }

    public String getString(String key) {
        Resolved resolved = resolve(key);
        if (resolved.fromEnv()) {
            return resolved.envValue();
        }
        JsonNode node = resolved.node();
        if (node.isTextual()) {
            return node.asText();
        }
        throw invalid(key, "string", false, resolved.varName());
    }

    public int getInt(String key) {
        Resolved resolved = resolve(key);
        if (resolved.fromEnv()) {
            try {
                return Integer.parseInt(resolved.envValue().trim());
            } catch (NumberFormatException e) {
                throw invalid(key, "int", true, resolved.varName());
            }
        }
        JsonNode node = resolved.node();
        if (node.isIntegralNumber() && node.canConvertToInt()) {
            return node.asInt();
        }
        throw invalid(key, "int", false, resolved.varName());
    }

    public long getLong(String key) {
        Resolved resolved = resolve(key);
        if (resolved.fromEnv()) {
            try {
                return Long.parseLong(resolved.envValue().trim());
            } catch (NumberFormatException e) {
                throw invalid(key, "long", true, resolved.varName());
            }
        }
        JsonNode node = resolved.node();
        if (node.isIntegralNumber() && node.canConvertToLong()) {
            return node.asLong();
        }
        throw invalid(key, "long", false, resolved.varName());
    }

    public double getDouble(String key) {
        Resolved resolved = resolve(key);
        double value;
        if (resolved.fromEnv()) {
            try {
                value = Double.parseDouble(resolved.envValue().trim());
            } catch (NumberFormatException e) {
                throw invalid(key, "double", true, resolved.varName());
            }
        } else {
            JsonNode node = resolved.node();
            if (!node.isNumber()) {
                throw invalid(key, "double", false, resolved.varName());
            }
            value = node.asDouble();
        }
        if (!Double.isFinite(value)) {
            throw invalid(key, "double", resolved.fromEnv(), resolved.varName());
        }
        return value;
    }

    public boolean getBool(String key) {
        Resolved resolved = resolve(key);
        if (resolved.fromEnv()) {
            String low = resolved.envValue().trim().toLowerCase(Locale.ROOT);
            if ("true".equals(low)) {
                return true;
            }
            if ("false".equals(low)) {
                return false;
            }
            throw invalid(key, "bool", true, resolved.varName());
        }
        JsonNode node = resolved.node();
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        throw invalid(key, "bool", false, resolved.varName());
    }

    public List<String> getStringList(String key) {
        Resolved resolved = resolve(key);
        if (resolved.fromEnv()) {
            String[] parts = resolved.envValue().split(",");
            List<String> items = new ArrayList<>();
            for (String part : parts) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    items.add(trimmed);
                }
            }
            if (items.isEmpty()) {
                throw missing(key);
            }
            return List.copyOf(items);
        }
        JsonNode node = resolved.node();
        if (!node.isArray()) {
            throw invalid(key, "string list", false, resolved.varName());
        }
        List<String> items = new ArrayList<>(node.size());
        for (JsonNode elem : node) {
            if (!elem.isTextual()) {
                throw invalid(key, "string list", false, resolved.varName());
            }
            items.add(elem.asText());
        }
        return List.copyOf(items);
    }

    public String secret(String name) {
        Objects.requireNonNull(name, "name");
        String val = env.get(name);
        if (val == null || val.isBlank()) {
            throw new ConfigException("Missing config: " + name + " (set it in secret-registry-service)", name, "secret-registry-service");
        }
        return val;
    }

    private Resolved resolve(String key) {
        Objects.requireNonNull(key, "key");
        String varName = envName(key);
        if (env.containsKey(varName)) {
            String val = env.get(varName);
            if (val == null || val.isBlank()) {
                throw missing(key);
            }
            return new Resolved(true, val, null, varName);
        }

        JsonNode cur = root;
        for (String part : key.split("\\.", -1)) {
            if (cur == null || !cur.isObject() || !cur.has(part)) {
                throw missing(key);
            }
            cur = cur.get(part);
        }

        if (cur == null || cur.isNull() || (cur.isTextual() && cur.asText().isBlank())) {
            throw missing(key);
        }
        return new Resolved(false, null, cur, varName);
    }

    private ConfigException missing(String key) {
        return new ConfigException("Missing config: " + key + " (set it in " + fileName + ")", key, fileName);
    }

    private ConfigException invalid(String key, String expected, boolean fromEnv, String varName) {
        String source = fromEnv ? ("env " + varName) : fileName;
        return new ConfigException(
                "Invalid config: " + key + " (expected " + expected + ", set it in " + source + ")",
                key,
                fileName);
    }

    private record Resolved(boolean fromEnv, String envValue, JsonNode node, String varName) {}
}
