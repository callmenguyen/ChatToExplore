package com.chattoexplore.web.figures;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keyset cursor {@code <anchorYear>:<id>} (Timeline §5). The kind tie-breaker is looked up from the id. */
public record Cursor(int anchorYear, long id) {

    private static final Pattern FORMAT = Pattern.compile("(-?\\d{1,9}):(\\d{1,18})");

    public static Cursor parse(String raw) {
        Matcher m = FORMAT.matcher(raw);
        if (!m.matches()) {
            throw new BadRequestException("malformed cursor: expected <year>:<id>");
        }
        return new Cursor(Integer.parseInt(m.group(1)), Long.parseLong(m.group(2)));
    }

    public String format() {
        return anchorYear + ":" + id;
    }
}
