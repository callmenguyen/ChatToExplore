package com.chattoexplore.chat;

import com.chattoexplore.chat.AgentApi.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Logger;

/** Text ReAct loop (ChatAgent §3.2–§4). One instance serves every request; per-request state lives in run(). */
public final class Agent {

    public static final String MSG_UNAVAILABLE = "Chatbot tạm thời không khả dụng";
    public static final String MSG_CANNOT_FINISH = "Không thể hoàn tất câu trả lời";
    static final String STATUS_THINKING = "Đang suy nghĩ…";
    static final String STATUS_DATA = "Đang tìm trong dữ liệu…";
    static final String STATUS_RECORD = "Đang đọc hồ sơ nhân vật…";
    static final String STATUS_WEB = "Đang tìm trên Google…";

    private static final Logger LOG = Logger.getLogger(Agent.class.getName());
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Prompts prompts;
    private final Llm llm;
    private final FigureTools figures;
    private final WebSearch web;
    private final int maxSteps;
    private final double ragMinScore;

    public Agent(Prompts prompts, Llm llm, FigureTools figures, WebSearch web, int maxSteps, double ragMinScore) {
        this.prompts = prompts;
        this.llm = llm;
        this.figures = figures;
        this.web = web;
        this.maxSteps = maxSteps;
        this.ragMinScore = ragMinScore;
    }

    /** Per-request facts the business rules depend on. */
    private static final class Context {
        final String question;
        final Map<Long, Integer> seen = new HashMap<>(); // id → anchorYear, from search_figures / get_figure
        final Map<Long, String> names = new HashMap<>();
        final Map<Long, Double> scores = new HashMap<>(); // best search score; get_figure counts as a sure match
        boolean webUsed;
        final Map<String, Source> sources = new LinkedHashMap<>();
        boolean searched;
        double bestScore = Double.NEGATIVE_INFINITY;
        long scrolled = -1;

        Context(String question) {
            this.question = question;
        }
    }

    public Answer run(String question, List<Message> history, Listener listener) throws AgentFailure {
        if (prompts.isWriteRequest(question) || acceptsAddOffer(question, history)) {
            return new Answer(prompts.refusal(), List.of());
        }
        List<Message> messages = new ArrayList<>();
        messages.add(new Message("system", prompts.system() + "\n\nCâu từ chối (dùng nguyên văn): " + prompts.refusal()));
        messages.addAll(history);
        messages.add(new Message("user", question));
        Context ctx = new Context(question);
        listener.status(STATUS_THINKING);

        for (int steps = 0; ; ) {
            String out = call(messages);
            ReActParser.Step step = ReActParser.parse(out);
            if (step instanceof ReActParser.Malformed bad) {
                LOG.info("Malformed LLM output (" + bad.reason() + "); one corrective retry");
                messages.add(new Message("assistant", out));
                messages.add(new Message("user", prompts.formatCorrection(bad.reason())));
                out = call(messages);
                step = ReActParser.parse(out);
                if (step instanceof ReActParser.Malformed again) {
                    LOG.warning("Malformed LLM output twice in one step (" + again.reason() + ")");
                    throw new AgentFailure("agent_failed", MSG_CANNOT_FINISH);
                }
            }
            if (step instanceof ReActParser.Final fin) {
                return finish(fin.answer(), ctx, listener);
            }
            ReActParser.Action action = (ReActParser.Action) step;
            if (++steps > maxSteps) {
                LOG.warning("Step limit chat.maxSteps=" + maxSteps + " reached");
                throw new AgentFailure("agent_failed", MSG_CANNOT_FINISH);
            }
            String observation = dispatch(action, ctx, listener);
            messages.add(new Message("assistant", action.text()));
            messages.add(new Message("user", "Observation: " + observation));
        }
    }

    /** "Có" right after an answer that offered to add the web information: adding is locked, so the fixed refusal. */
    private boolean acceptsAddOffer(String question, List<Message> history) {
        if (history.isEmpty()) return false;
        Message last = history.getLast();
        return "assistant".equals(last.role()) && last.content().strip().endsWith(prompts.addOffer()) && prompts.isYes(question);
    }

    /**
     * Business rules on the final answer that must not depend on the model following instructions:
     * scroll to the figure the answer is about when the model did not (ChatAgent §4), and after a web answer about
     * something our data lacks, offer to add it (the offer can only end in the refusal, since adding is locked).
     */
    private Answer finish(String answer, Context ctx, Listener listener) {
        if (ctx.scrolled < 0) {
            String text = Normalizer.normalize(answer, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
            ctx.names.entrySet().stream()
                    .filter(e -> ctx.scores.get(e.getKey()) >= ragMinScore)
                    .filter(e -> text.contains(Normalizer.normalize(e.getValue(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT)))
                    .max(Comparator.comparingDouble(e -> ctx.scores.get(e.getKey())))
                    .ifPresent(e -> {
                        listener.scrollTo(e.getKey(), ctx.seen.get(e.getKey()));
                        ctx.scrolled = e.getKey();
                    });
        }
        String markdown = answer;
        if (ctx.webUsed && !prompts.disputes(ctx.question) && !answer.strip().endsWith(prompts.addOffer())) {
            markdown = answer.strip() + "\n\n" + prompts.addOffer();
        }
        return new Answer(markdown, List.copyOf(ctx.sources.values()));
    }

    private String call(List<Message> messages) throws AgentFailure {
        try {
            return llm.complete(messages);
        } catch (LlmUnavailable e) {
            LOG.warning("LLM unavailable: " + e.getMessage());
            throw new AgentFailure("unavailable", MSG_UNAVAILABLE);
        }
    }

    private String dispatch(ReActParser.Action a, Context ctx, Listener listener) {
        ObjectNode in = a.input();
        try {
            return switch (a.tool()) {
                case "search_figures" -> searchFigures(text(in, "query"), ctx, listener);
                case "get_figure" -> getFigure(id(in), ctx, listener);
                case "web_search" -> webSearch(text(in, "query"), ctx, listener);
                case "scroll_to" -> scrollTo(id(in), ctx, listener);
                default -> throw new IllegalStateException("parser accepted unknown tool " + a.tool());
            };
        } catch (BadInput e) {
            return "Lỗi: Action Input không hợp lệ cho " + a.tool() + ": " + e.getMessage();
        } catch (ToolFailure e) {
            LOG.warning(a.tool() + " failed: " + e.getMessage());
            String error = "Lỗi: " + a.tool() + " không thực hiện được (" + e.getMessage() + ")";
            // without the web there is no source: say so instead of answering from the model's own memory
            return "web_search".equals(a.tool())
                    ? error + ". Hãy nói với người dùng là chưa tìm được trên web lúc này; không trả lời bằng hiểu biết riêng."
                    : error;
        }
    }

    private String searchFigures(String query, Context ctx, Listener listener) throws ToolFailure {
        listener.status(STATUS_DATA);
        SearchResult r = figures.search(query);
        ctx.searched = true;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Hit h : r.hits()) {
            ctx.seen.put(h.id(), h.anchorYear());
            ctx.names.put(h.id(), h.name());
            ctx.scores.merge(h.id(), h.score(), Math::max);
            ctx.bestScore = Math.max(ctx.bestScore, h.score());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", h.id());
            row.put("name", h.name());
            row.put("kind", h.kind());
            row.put("years", h.years());
            row.put("shortInfo", h.shortInfo());
            row.put("score", Math.round(h.score() * 100) / 100.0);
            rows.add(row);
        }
        Map<String, Object> obs = new LinkedHashMap<>();
        obs.put("results", rows);
        if (r.note() != null) {
            obs.put("note", r.note());
        }
        return json(obs);
    }

    private String getFigure(long id, Context ctx, Listener listener) throws ToolFailure {
        listener.status(STATUS_RECORD);
        Optional<FigureRecord> rec = figures.get(id);
        if (rec.isEmpty()) {
            return "Không có nhân vật với id " + id + " trong dữ liệu.";
        }
        ctx.seen.put(id, rec.get().anchorYear());
        if (rec.get().fields().get("name") instanceof String name) {
            ctx.names.put(id, name);
            ctx.scores.put(id, Double.POSITIVE_INFINITY);
        }
        return json(rec.get().fields());
    }

    private String webSearch(String query, Context ctx, Listener listener) throws ToolFailure {
        boolean disputed = prompts.disputes(ctx.question);
        if (!disputed && !ctx.searched) {
            return "Không được dùng web_search lúc này: hãy gọi search_figures trước.";
        }
        if (!disputed && ctx.bestScore >= ragMinScore) {
            return "Không được dùng web_search: dữ liệu đã có nhân vật phù hợp (điểm " + Math.round(ctx.bestScore * 100) / 100.0
                    + "). Hãy trả lời từ dữ liệu.";
        }
        listener.status(STATUS_WEB);
        WebResult r = web.search(query);
        ctx.webUsed = true;
        for (Source s : r.sources()) {
            ctx.sources.putIfAbsent(s.url(), s);
        }
        Map<String, Object> obs = new LinkedHashMap<>();
        obs.put("text", r.text());
        obs.put("sources", r.sources().stream().map(s -> Map.of("title", s.title(), "url", s.url())).toList());
        obs.put("reminder", "Câu trả lời phải nói rõ thông tin lấy từ web.");
        return json(obs);
    }

    private String scrollTo(long id, Context ctx, Listener listener) {
        if (!ctx.seen.containsKey(id)) {
            return "Lỗi: scroll_to chỉ dùng cho id vừa nhận từ search_figures hoặc get_figure.";
        }
        if (ctx.scrolled != id) {
            listener.scrollTo(id, ctx.seen.get(id));
            ctx.scrolled = id;
        }
        return "ok";
    }

    private static final class BadInput extends Exception {
        BadInput(String message) {
            super(message);
        }
    }

    private static String text(ObjectNode in, String field) throws BadInput {
        JsonNode v = in.get(field);
        if (v == null || !v.isTextual() || v.asText().isBlank()) {
            throw new BadInput("cần \"" + field + "\" là chuỗi không rỗng");
        }
        return v.asText().strip();
    }

    private static long id(ObjectNode in) throws BadInput {
        JsonNode v = in.get("id");
        if (v != null && v.isIntegralNumber() && v.canConvertToLong()) {
            return v.asLong();
        }
        if (v != null && v.isTextual() && v.asText().strip().matches("\\d{1,18}")) {
            return Long.parseLong(v.asText().strip());
        }
        throw new BadInput("cần \"id\" là số nguyên");
    }

    private static String json(Object o) {
        try {
            return JSON.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
