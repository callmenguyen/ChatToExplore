package com.chattoexplore.chat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Every prompt text lives in a file under chat.promptsDir (ChatAgent §4, ADR 0005); loaded once at startup. */
public record Prompts(String system, String refusal, String correctionTemplate, List<Pattern> writeIntent, List<String> disputePhrases,
        String addOffer, List<Pattern> affirm) {

    public static final List<String> FILES = List.of("system.md", "tools.md", "examples.md", "refusal.txt", "format-correction.txt",
            "write-intent.txt", "dispute.txt", "add-offer.txt", "affirm.txt");

    public static Prompts load(Path dir) {
        String system = read(dir, "system.md") + "\n\n" + read(dir, "tools.md") + "\n\n" + read(dir, "examples.md");
        List<String> disputes = lines(dir, "dispute.txt").stream().map(s -> s.toLowerCase(Locale.ROOT)).toList();
        return new Prompts(system.strip(), read(dir, "refusal.txt"), read(dir, "format-correction.txt"), patterns(dir, "write-intent.txt"),
                disputes, read(dir, "add-offer.txt"), patterns(dir, "affirm.txt"));
    }

    private static List<Pattern> patterns(Path dir, String name) {
        return lines(dir, name).stream().map(l -> {
            try {
                return Pattern.compile(l, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);
            } catch (PatternSyntaxException e) {
                throw new IllegalStateException("Invalid pattern in " + dir.resolve(name) + ": " + l);
            }
        }).toList();
    }

    /** A reply that accepts the add offer (affirm.txt). */
    public boolean isYes(String reply) {
        return affirm.stream().anyMatch(p -> p.matcher(reply).find());
    }

    public boolean isWriteRequest(String question) {
        return writeIntent.stream().anyMatch(p -> p.matcher(question).find());
    }

    public boolean disputes(String question) {
        String q = question.toLowerCase(Locale.ROOT);
        return disputePhrases.stream().anyMatch(q::contains);
    }

    public String formatCorrection(String reason) {
        return correctionTemplate.replace("{reason}", reason);
    }

    private static String read(Path dir, String name) {
        Path p = dir.resolve(name);
        try {
            String s = Files.readString(p, StandardCharsets.UTF_8).strip();
            if (s.isEmpty()) {
                throw new IllegalStateException("Prompt file is empty: " + p);
            }
            return s;
        } catch (IOException e) {
            throw new IllegalStateException("Missing prompt file: " + p + " (chat.promptsDir in config.json)");
        }
    }

    private static List<String> lines(Path dir, String name) {
        return read(dir, name).lines().map(String::strip).filter(l -> !l.isEmpty() && !l.startsWith("#")).toList();
    }
}
