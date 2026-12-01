package com.chattoexplore.chat;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ReActParserTest {

    @Test
    void parsesAnAction() {
        ReActParser.Step s = ReActParser.parse("Thought: tìm\nAction: search_figures\nAction Input: {\"query\": \"Trần Hưng Đạo\"}");
        ReActParser.Action a = assertInstanceOf(ReActParser.Action.class, s);
        assertEquals("search_figures", a.tool());
        assertEquals("Trần Hưng Đạo", a.input().get("query").asText());
    }

    @Test
    void acceptsCodeFencesBackticksAndCutsAHallucinatedObservation() {
        ReActParser.Action a = assertInstanceOf(ReActParser.Action.class, ReActParser.parse(
                "Thought: x\nAction: `get_figure`\nAction Input: ```json\n{\"id\": 7}\n```\nObservation: {\"fake\":1}\nFinal Answer: bịa"));
        assertEquals("get_figure", a.tool());
        assertEquals(7, a.input().get("id").asInt());
        assertFalse(a.text().contains("Observation"));
    }

    @Test
    void parsesAMultilineFinalAnswer() {
        ReActParser.Final f = assertInstanceOf(ReActParser.Final.class,
                ReActParser.parse("Thought: đủ rồi\nFinal Answer: **Ngô Quyền**\n\n- Thắng trận Bạch Đằng 938"));
        assertEquals("**Ngô Quyền**\n\n- Thắng trận Bạch Đằng 938", f.answer());
    }

    @Test
    void actionBeforeFinalAnswerWins() {
        assertInstanceOf(ReActParser.Action.class,
                ReActParser.parse("Action: search_figures\nAction Input: {\"query\":\"a\"}\nFinal Answer: x"));
    }

    @Test
    void malformedOutputsSayWhy() {
        assertMalformed("Tôi nghĩ là Trần Hưng Đạo.", "Action");
        assertMalformed("Thought: x\nAction: search_figures", "Action Input");
        assertMalformed("Thought: x\nAction: search_figures\nAction Input: query=abc", "JSON");
        assertMalformed("Thought: x\nAction: search_figures\nAction Input: [1,2]", "JSON");
        assertMalformed("Thought: x\nAction: delete_figure\nAction Input: {}", "delete_figure");
        assertMalformed("Thought: x\nFinal Answer:   ", "Final Answer");
        assertMalformed("", "Action");
    }

    private static void assertMalformed(String raw, String reasonPart) {
        ReActParser.Malformed m = assertInstanceOf(ReActParser.Malformed.class, ReActParser.parse(raw), raw);
        assertTrue(m.reason().contains(reasonPart), m.reason());
    }
}
