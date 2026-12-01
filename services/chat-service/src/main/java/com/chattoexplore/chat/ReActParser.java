package com.chattoexplore.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Strict parser for the text ReAct format (ChatAgent §3.2, ADR 0005). */
public final class ReActParser {

    public static final Set<String> TOOLS = Set.of("search_figures", "get_figure", "web_search", "scroll_to");

    public sealed interface Step permits Action, Final, Malformed {}

    /** text = the model output up to the end of the action (what goes back into the transcript). */
    public record Action(String tool, ObjectNode input, String text) implements Step {}

    public record Final(String answer) implements Step {}

    public record Malformed(String reason) implements Step {}

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern OBSERVATION = Pattern.compile("(?m)^\\s*Observation\\s*:");
    private static final Pattern ACTION = Pattern.compile("(?m)^\\s*Action\\s*:(.*)$");
    private static final Pattern ACTION_INPUT = Pattern.compile("(?m)^\\s*Action Input\\s*:");
    private static final Pattern FINAL = Pattern.compile("(?m)^\\s*Final Answer\\s*:");

    private ReActParser() {}

    public static Step parse(String raw) {
        String text = raw == null ? "" : raw.replace("\r\n", "\n");
        Matcher obs = OBSERVATION.matcher(text);
        if (obs.find()) {
            text = text.substring(0, obs.start()); // the model must not write observations itself
        }
        Matcher action = ACTION.matcher(text);
        Matcher fin = FINAL.matcher(text);
        boolean hasAction = action.find();
        boolean hasFinal = fin.find();
        if (hasAction && (!hasFinal || action.start() < fin.start())) {
            String tool = action.group(1).trim().replace("`", "").trim();
            if (!TOOLS.contains(tool)) {
                return new Malformed("công cụ không tồn tại: " + tool);
            }
            Matcher input = ACTION_INPUT.matcher(text);
            if (!input.find(action.end())) {
                return new Malformed("thiếu Action Input");
            }
            String json = stripFences(text.substring(input.end()).trim());
            JsonNode node;
            try {
                node = JSON.readTree(json);
            } catch (Exception e) {
                return new Malformed("Action Input không phải JSON hợp lệ");
            }
            if (!(node instanceof ObjectNode obj)) {
                return new Malformed("Action Input phải là một đối tượng JSON");
            }
            return new Action(tool, obj, text.trim());
        }
        if (hasFinal) {
            String answer = text.substring(fin.end()).trim();
            return answer.isEmpty() ? new Malformed("Final Answer rỗng") : new Final(answer);
        }
        return new Malformed("không có Action hoặc Final Answer");
    }

    private static String stripFences(String s) {
        String t = s;
        if (t.startsWith("```")) {
            int nl = t.indexOf('\n');
            t = nl < 0 ? "" : t.substring(nl + 1);
        }
        int end = t.lastIndexOf("```");
        if (end >= 0) {
            t = t.substring(0, end);
        }
        return t.trim();
    }
}
