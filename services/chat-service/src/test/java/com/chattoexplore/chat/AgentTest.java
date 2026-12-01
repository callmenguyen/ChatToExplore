package com.chattoexplore.chat;

import static org.junit.jupiter.api.Assertions.*;

import com.chattoexplore.chat.AgentApi.*;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** ReAct loop with a scripted fake LLM and fake tools (test doubles only). */
class AgentTest {

    static final Prompts PROMPTS = Prompts.load(Path.of("prompts"));

    static final class ScriptedLlm implements Llm {
        final Deque<String> outputs;
        final List<List<Message>> calls = new ArrayList<>();
        boolean down;

        ScriptedLlm(String... outputs) {
            this.outputs = new ArrayDeque<>(List.of(outputs));
        }

        @Override
        public String complete(List<Message> messages) throws LlmUnavailable {
            calls.add(List.copyOf(messages));
            if (down) throw new LlmUnavailable("connect refused");
            if (outputs.isEmpty()) throw new AssertionError("LLM called more times than scripted");
            return outputs.poll();
        }
    }

    static final class FakeFigures implements FigureTools {
        double score = 0.83;
        List<String> queries = new ArrayList<>();
        boolean fail;

        @Override
        public SearchResult search(String query) throws ToolFailure {
            queries.add(query);
            if (fail) throw new ToolFailure("database unavailable");
            return new SearchResult(List.of(new Hit(42, "Trần Hưng Đạo", "figure", "1228–1300", "Quốc công tiết chế", score, 1228)), null);
        }

        @Override
        public Optional<FigureRecord> get(long id) {
            return id == 7 ? Optional.of(new FigureRecord(7, null, Map.of("id", 7, "name", "Ngô Quyền"))) : Optional.empty();
        }
    }

    static final class FakeWeb implements WebSearch {
        List<String> queries = new ArrayList<>();
        boolean fail;

        @Override
        public WebResult search(String query) throws ToolFailure {
            queries.add(query);
            if (fail) throw new ToolFailure("web search failed: ClientError 429");
            return new WebResult("Theo web: ...", List.of(new Source("Wikipedia", "https://vi.wikipedia.org/wiki/X")));
        }
    }

    static final class Events implements Listener {
        final List<String> log = new ArrayList<>();

        @Override
        public void status(String text) {
            log.add("status:" + text);
        }

        @Override
        public void scrollTo(long figureId, Integer anchorYear) {
            log.add("scroll:" + figureId + ":" + anchorYear);
        }
    }

    static String action(String tool, String json) {
        return "Thought: t\nAction: " + tool + "\nAction Input: " + json;
    }

    static String fin(String text) {
        return "Thought: xong\nFinal Answer: " + text;
    }

    final FakeFigures figures = new FakeFigures();
    final FakeWeb web = new FakeWeb();
    final Events events = new Events();

    Agent agent(ScriptedLlm llm, int maxSteps) {
        return new Agent(PROMPTS, llm, figures, web, maxSteps, 0.5);
    }

    @Test
    void ch03AnswersFromOurDataAndScrollsToTheCard() throws Exception {
        ScriptedLlm llm = new ScriptedLlm(action("search_figures", "{\"query\":\"Trần Hưng Đạo\"}"),
                action("scroll_to", "{\"id\": 42}"), fin("**Trần Hưng Đạo** (1228–1300) ..."));
        Answer a = agent(llm, 5).run("Trần Hưng Đạo là ai?", List.of(), events);
        assertEquals("**Trần Hưng Đạo** (1228–1300) ...", a.markdown());
        assertEquals(List.of(), a.sources());
        assertEquals(List.of("status:Đang suy nghĩ…", "status:Đang tìm trong dữ liệu…", "scroll:42:1228"), events.log);
        List<Message> last = llm.calls.get(2);
        assertEquals("system", last.get(0).role());
        assertTrue(last.get(2).content().startsWith("Thought: t\nAction: search_figures"));
        assertTrue(last.get(3).content().startsWith("Observation: {\"results\":[{\"id\":42"), last.get(3).content());
        assertEquals("Observation: ok", last.get(5).content());
    }

    @Test
    void historyComesBetweenTheSystemPromptAndTheQuestion() throws Exception {
        ScriptedLlm llm = new ScriptedLlm(fin("ok"));
        agent(llm, 5).run("và ông ấy mất năm nào?", List.of(new Message("user", "Lê Lợi là ai?"), new Message("assistant", "Vua Lê Thái Tổ")), events);
        List<String> roles = llm.calls.get(0).stream().map(Message::role).toList();
        assertEquals(List.of("system", "user", "assistant", "user"), roles);
        assertEquals("và ông ấy mất năm nào?", llm.calls.get(0).get(3).content());
        assertTrue(llm.calls.get(0).get(0).content().contains(PROMPTS.refusal()));
    }

    @Test
    void ch08WriteRequestsGetTheFixedRefusalWithoutCallingTheLlm() throws Exception {
        ScriptedLlm llm = new ScriptedLlm();
        Answer a = agent(llm, 5).run("Thêm Nguyễn Văn A vào timeline", List.of(), events);
        assertEquals("Hiện tại bạn chưa có quyền thêm hoặc sửa thông tin danh nhân.", a.markdown());
        assertTrue(llm.calls.isEmpty());
        assertTrue(events.log.isEmpty());
    }

    @Test
    void oneCorrectiveRetryFixesAMalformedOutput() throws Exception {
        ScriptedLlm llm = new ScriptedLlm("Tôi nghĩ là ông ấy là tướng.", fin("ok"));
        assertEquals("ok", agent(llm, 5).run("Trần Hưng Đạo là ai?", List.of(), events).markdown());
        Message correction = llm.calls.get(1).get(llm.calls.get(1).size() - 1);
        assertTrue(correction.content().contains("không có Action hoặc Final Answer"), correction.content());
    }

    @Test
    void ch12MalformedTwiceInOneStepFails() {
        ScriptedLlm llm = new ScriptedLlm("blah", "still blah");
        AgentFailure f = assertThrows(AgentFailure.class, () -> agent(llm, 5).run("Trần Hưng Đạo là ai?", List.of(), events));
        assertEquals("agent_failed", f.code());
        assertEquals("Không thể hoàn tất câu trả lời", f.getMessage());
    }

    @Test
    void ch13StepLimitFails() {
        String search = action("search_figures", "{\"query\":\"x\"}");
        ScriptedLlm llm = new ScriptedLlm(search, search, search);
        AgentFailure f = assertThrows(AgentFailure.class, () -> agent(llm, 2).run("x là ai?", List.of(), events));
        assertEquals("agent_failed", f.code());
        assertEquals(3, llm.calls.size());
        assertEquals(2, figures.queries.size());
    }

    @Test
    void ch11LlmDownIsUnavailable() {
        ScriptedLlm llm = new ScriptedLlm();
        llm.down = true;
        AgentFailure f = assertThrows(AgentFailure.class, () -> agent(llm, 5).run("x là ai?", List.of(), events));
        assertEquals("unavailable", f.code());
        assertEquals("Chatbot tạm thời không khả dụng", f.getMessage());
    }

    @Test
    void scrollToOnlyForIdsFoundInThisRequest() throws Exception {
        ScriptedLlm llm = new ScriptedLlm(action("scroll_to", "{\"id\": 99}"), action("get_figure", "{\"id\": \"7\"}"),
                action("scroll_to", "{\"id\": 7}"), action("scroll_to", "{\"id\": 7}"), fin("ok"));
        agent(llm, 5).run("Ngô Quyền?", List.of(), events);
        assertTrue(llm.calls.get(1).getLast().content().contains("scroll_to chỉ dùng cho id"));
        assertEquals(List.of("status:Đang suy nghĩ…", "status:Đang đọc hồ sơ nhân vật…", "scroll:7:null"), events.log);
    }

    @Test
    void ch06WebSearchOnlyAfterAWeakDataMatchAndItsSourcesAreReturned() throws Exception {
        figures.score = 0.31;
        ScriptedLlm llm = new ScriptedLlm(action("web_search", "{\"query\":\"Nguyễn Văn Z\"}"),
                action("search_figures", "{\"query\":\"Nguyễn Văn Z\"}"), action("web_search", "{\"query\":\"Nguyễn Văn Z\"}"),
                fin("Theo thông tin trên web, ..."));
        Answer a = agent(llm, 5).run("Nguyễn Văn Z là ai?", List.of(), events);
        assertTrue(llm.calls.get(1).getLast().content().contains("hãy gọi search_figures trước"));
        assertEquals(List.of("Nguyễn Văn Z"), web.queries);
        assertEquals(List.of(new Source("Wikipedia", "https://vi.wikipedia.org/wiki/X")), a.sources());
        assertTrue(events.log.contains("status:Đang tìm trên Google…"));
    }

    @Test
    void webSearchIsRefusedWhenOurDataMatchesWell() throws Exception {
        ScriptedLlm llm = new ScriptedLlm(action("search_figures", "{\"query\":\"Trần Hưng Đạo\"}"),
                action("web_search", "{\"query\":\"Trần Hưng Đạo\"}"), fin("ok"));
        Answer a = agent(llm, 5).run("Trần Hưng Đạo là ai?", List.of(), events);
        assertTrue(llm.calls.get(2).getLast().content().contains("dữ liệu đã có nhân vật phù hợp"));
        assertTrue(web.queries.isEmpty());
        assertEquals(List.of(), a.sources());
    }

    @Test
    void ch07ADisputeAllowsWebSearchEvenWithAGoodMatch() throws Exception {
        ScriptedLlm llm = new ScriptedLlm(action("search_figures", "{\"query\":\"Trần Hưng Đạo\"}"),
                action("web_search", "{\"query\":\"Trần Hưng Đạo năm sinh\"}"), fin("Dữ liệu của chúng tôi ghi..., còn web ghi..."));
        Answer a = agent(llm, 5).run("Thông tin về Trần Hưng Đạo bị sai", List.of(), events);
        assertEquals(List.of("Trần Hưng Đạo năm sinh"), web.queries);
        assertEquals(1, a.sources().size());
    }

    @Test
    void toolFailuresAndBadInputBecomeObservations() throws Exception {
        figures.fail = true;
        ScriptedLlm llm = new ScriptedLlm(action("search_figures", "{}"), action("search_figures", "{\"query\":\"x\"}"),
                fin("Xin lỗi, hiện không tra được dữ liệu."));
        agent(llm, 5).run("x là ai?", List.of(), events);
        assertTrue(llm.calls.get(1).getLast().content().contains("Action Input không hợp lệ"));
        assertTrue(llm.calls.get(2).getLast().content().contains("database unavailable"));
    }

    @Test
    void ch03TheAgentScrollsWhenTheModelAnswersAboutAMatchedFigureWithoutCallingScrollTo() throws Exception {
        ScriptedLlm llm = new ScriptedLlm(action("search_figures", "{\"query\":\"Trần Hưng Đạo\"}"), fin("**Trần Hưng Đạo** (1228–1300) là ..."));
        agent(llm, 5).run("Trần Hưng Đạo có công gì?", List.of(), events);
        assertEquals(List.of("status:Đang suy nghĩ…", "status:Đang tìm trong dữ liệu…", "scroll:42:1228"), events.log);
    }

    @Test
    void theAgentScrollsToAFigureReadWithGetFigureWhenTheAnswerNamesIt() throws Exception {
        ScriptedLlm llm = new ScriptedLlm(action("get_figure", "{\"id\": 7}"), fin("ngô quyền đánh thắng quân Nam Hán năm 938."));
        agent(llm, 5).run("Ngô Quyền?", List.of(), events);
        assertEquals("scroll:7:null", events.log.getLast());
    }

    @Test
    void noAutomaticScrollForAWeakMatchOrAnAnswerThatDoesNotNameTheFigure() throws Exception {
        ScriptedLlm llm = new ScriptedLlm(action("search_figures", "{\"query\":\"Trần Hưng Đạo\"}"), fin("Tôi không chắc."));
        agent(llm, 5).run("Trần Hưng Đạo?", List.of(), events);
        figures.score = 0.31;
        llm = new ScriptedLlm(action("search_figures", "{\"query\":\"Trần Hưng\"}"), fin("Trần Hưng Đạo thì có, nhưng không phải người bạn hỏi."));
        agent(llm, 5).run("Trần Hưng X là ai?", List.of(), events);
        assertTrue(events.log.stream().noneMatch(e -> e.startsWith("scroll:")), events.log.toString());
    }

    @Test
    void ch06AWebAnswerAboutSomethingNotInOurDataEndsWithTheOfferToAddIt() throws Exception {
        figures.score = 0.31;
        ScriptedLlm llm = new ScriptedLlm(action("search_figures", "{\"query\":\"Nguyễn Văn Z\"}"),
                action("web_search", "{\"query\":\"Nguyễn Văn Z\"}"), fin("Theo thông tin trên web, Nguyễn Văn Z là ..."));
        Answer a = agent(llm, 5).run("Nguyễn Văn Z là ai?", List.of(), events);
        assertEquals("Theo thông tin trên web, Nguyễn Văn Z là ...\n\n" + PROMPTS.addOffer(), a.markdown());
        assertEquals(1, a.sources().size());
    }

    @Test
    void noOfferForADisputeAboutOurDataOrWhenTheWebSearchFailed() throws Exception {
        ScriptedLlm llm = new ScriptedLlm(action("search_figures", "{\"query\":\"Trần Hưng Đạo\"}"),
                action("web_search", "{\"query\":\"Trần Hưng Đạo năm sinh\"}"), fin("Dữ liệu của chúng tôi ghi..., còn web ghi..."));
        assertFalse(agent(llm, 5).run("Thông tin về Trần Hưng Đạo bị sai", List.of(), events).markdown().contains(PROMPTS.addOffer()));
        figures.score = 0.31;
        web.fail = true;
        llm = new ScriptedLlm(action("search_figures", "{\"query\":\"Nguyễn Văn Z\"}"),
                action("web_search", "{\"query\":\"Nguyễn Văn Z\"}"), fin("Không tìm được thông tin."));
        assertEquals("Không tìm được thông tin.", agent(llm, 5).run("Nguyễn Văn Z là ai?", List.of(), events).markdown());
        String observation = llm.calls.get(2).getLast().content();
        assertTrue(observation.contains("ClientError 429") && observation.contains("không trả lời bằng hiểu biết riêng"), observation);
    }

    @Test
    void yesToTheOfferGetsTheFixedRefusalWithoutCallingTheLlm() throws Exception {
        List<Message> history = List.of(new Message("user", "Nguyễn Văn Z là ai?"),
                new Message("assistant", "Theo web, ...\n\n" + PROMPTS.addOffer()));
        for (String yes : new String[] {"Có", "ok, bổ sung đi", "đồng ý"}) {
            ScriptedLlm llm = new ScriptedLlm();
            assertEquals(PROMPTS.refusal(), agent(llm, 5).run(yes, history, events).markdown(), yes);
            assertTrue(llm.calls.isEmpty());
        }
    }

    @Test
    void otherRepliesAfterTheOfferAndYesWithoutAnOfferGoToTheLlm() throws Exception {
        List<Message> offered = List.of(new Message("user", "Nguyễn Văn Z là ai?"), new Message("assistant", "Theo web, ...\n\n" + PROMPTS.addOffer()));
        ScriptedLlm llm = new ScriptedLlm(fin("Vâng, không sao."));
        assertEquals("Vâng, không sao.", agent(llm, 5).run("Không", offered, events).markdown());
        llm = new ScriptedLlm(fin("ok"));
        agent(llm, 5).run("Có", List.of(new Message("user", "Lê Lợi là ai?"), new Message("assistant", "Vua Lê Thái Tổ")), events);
        assertEquals(1, llm.calls.size());
    }
}
