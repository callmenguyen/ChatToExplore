package com.chattoexplore.chat;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Types shared by the agent and its collaborators (each one has a test double in the tests only). */
public final class AgentApi {

    private AgentApi() {}

    public record Message(String role, String content) {}

    public record Source(String title, String url) {}

    public record Answer(String markdown, List<Source> sources) {}

    /** score: cosine similarity of the query to the figure (0..1), the value compared with chat.ragMinScore. */
    public record Hit(long id, String name, String kind, String years, String shortInfo, double score, Integer anchorYear) {}

    /** note is non-null when the search ran in a reduced mode (e.g. keyword only) and says why. */
    public record SearchResult(List<Hit> hits, String note) {}

    public record FigureRecord(long id, Integer anchorYear, Map<String, Object> fields) {}

    public record WebResult(String text, List<Source> sources) {}

    public interface Llm {
        String complete(List<Message> messages) throws LlmUnavailable;
    }

    public interface FigureTools {
        SearchResult search(String query) throws ToolFailure;

        Optional<FigureRecord> get(long id) throws ToolFailure;
    }

    public interface WebSearch {
        WebResult search(String query) throws ToolFailure;
    }

    public interface Listener {
        void status(String text);

        void scrollTo(long figureId, Integer anchorYear);
    }

    /** The LLM could not be reached or gave no usable reply; the message names the reason, never a secret. */
    public static final class LlmUnavailable extends Exception {
        public LlmUnavailable(String message) {
            super(message);
        }
    }

    /** A tool could not run; reported to the model as the observation, so it can answer honestly. */
    public static final class ToolFailure extends Exception {
        public ToolFailure(String message) {
            super(message);
        }
    }

    /** The request ends with an error event; code is a CTE1 error code (docs/protocol.md §4). */
    public static final class AgentFailure extends Exception {
        private final String code;

        public AgentFailure(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }
}
