package com.chattoexplore.chat;

import static org.junit.jupiter.api.Assertions.*;

import com.chattoexplore.chat.AgentApi.*;
import com.chattoexplore.protocol.CteServer;
import com.chattoexplore.protocol.Frame;
import com.chattoexplore.protocol.MessageType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Registry, LLM and search-service clients against local test servers. */
class ClientsTest {

    static final int MAX = 1 << 20;
    static final ObjectMapper JSON = new ObjectMapper();
    final Map<String, Object> registryValues = new HashMap<>();
    CteServer registry;
    CteServer search;
    HttpServer llm;

    @AfterEach
    void stop() throws Exception {
        if (registry != null) registry.close();
        if (search != null) search.close();
        if (llm != null) llm.stop(0);
    }

    RegistryClient registry() throws Exception {
        registry = CteServer.start("127.0.0.1", 0, MAX, (f, send) -> {
            String key = (String) f.payload().get("key");
            Object v = registryValues.get(key);
            if ("!forbidden".equals(v)) {
                send.accept(new Frame(MessageType.ERROR, f.requestId(), Map.of("code", "forbidden", "message", "no")));
                return;
            }
            Map<String, Object> p = new HashMap<>();
            p.put("key", key);
            p.put("value", v);
            p.put("updatedAt", v == null ? null : "t");
            send.accept(new Frame(MessageType.REGISTRY_VALUE, f.requestId(), p));
        });
        return new RegistryClient("127.0.0.1", registry.port(), Duration.ofSeconds(2), MAX);
    }

    static int freePort() throws Exception {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    @Test
    void registryValueUnsetRefusedUnreachable() throws Exception {
        RegistryClient c = registry();
        registryValues.put("LLM_BASE_URL", "http://llm");
        registryValues.put("LLM_API_KEY", "!forbidden");
        assertEquals("http://llm", c.get("LLM_BASE_URL").orElseThrow());
        assertTrue(c.get("GEMINI_API_KEY").isEmpty());
        RegistryClient.Unavailable e = assertThrows(RegistryClient.Unavailable.class, () -> c.require("GEMINI_API_KEY"));
        assertEquals("GEMINI_API_KEY is not set in secret-registry-service (set it: scripts/registry.sh set GEMINI_API_KEY)", e.getMessage());
        e = assertThrows(RegistryClient.Unavailable.class, () -> c.get("LLM_API_KEY"));
        assertTrue(e.getMessage().contains("refused LLM_API_KEY"));
        int port = freePort();
        e = assertThrows(RegistryClient.Unavailable.class, () -> new RegistryClient("127.0.0.1", port, Duration.ofSeconds(1), MAX).get("X"));
        assertTrue(e.getMessage().contains("unreachable at 127.0.0.1:" + port));
    }

    OpenAiCompatibleLlm llm(int status, String body, AtomicReference<JsonNode> seenBody, AtomicReference<String> seenAuth, long delayMs) throws Exception {
        llm = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        llm.createContext("/v1/chat/completions", ex -> {
            seenBody.set(JSON.readTree(ex.getRequestBody()));
            seenAuth.set(ex.getRequestHeaders().getFirst("Authorization"));
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ignored) {
            }
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        llm.start();
        RegistryClient reg = registry();
        registryValues.put("LLM_BASE_URL", "http://127.0.0.1:" + llm.getAddress().getPort() + "/v1");
        registryValues.put("LLM_API_KEY", "sk-test");
        return new OpenAiCompatibleLlm(reg, "owner-model", 0.2, 512, "none", Duration.ofSeconds(1));
    }

    @Test
    void llmSendsTheOpenAiRequestAndReturnsTheContent() throws Exception {
        AtomicReference<JsonNode> body = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        OpenAiCompatibleLlm c = llm(200, "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Thought: x\\nFinal Answer: chào\"}}]}", body, auth, 0);
        assertEquals("Thought: x\nFinal Answer: chào", c.complete(List.of(new Message("system", "s"), new Message("user", "Xin chào"))));
        assertEquals("Bearer sk-test", auth.get());
        assertEquals("owner-model", body.get().get("model").asText());
        assertEquals("Xin chào", body.get().get("messages").get(1).get("content").asText());
        assertEquals("\nObservation:", body.get().get("stop").get(0).asText());
        assertEquals(512, body.get().get("max_tokens").asInt());
        assertEquals("none", body.get().get("reasoning_effort").asText());
    }

    @Test
    void llmFailuresAreUnavailableWithAReasonButNoSecret() throws Exception {
        AtomicReference<JsonNode> body = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        LlmUnavailable e = assertThrows(LlmUnavailable.class, () -> llm(503, "down", body, auth, 0).complete(List.of(new Message("user", "x"))));
        assertEquals("LLM returned HTTP 503", e.getMessage());
        stop();
        e = assertThrows(LlmUnavailable.class, () -> llm(200, "{\"choices\":[]}", body, auth, 0).complete(List.of(new Message("user", "x"))));
        assertTrue(e.getMessage().contains("no choices"));
        stop();
        e = assertThrows(LlmUnavailable.class, () -> llm(404, "{\"error\":{\"message\":\"model \\\"m\\\" not found\"}}", body, auth, 0)
                .complete(List.of(new Message("user", "x"))));
        assertEquals("LLM returned HTTP 404: model \"m\" not found", e.getMessage());
        stop();
        e = assertThrows(LlmUnavailable.class, () -> llm(200,
                "{\"choices\":[{\"message\":{\"content\":\"\",\"reasoning\":\"...\"},\"finish_reason\":\"length\"}]}", body, auth, 0)
                .complete(List.of(new Message("user", "x"))));
        assertEquals("LLM reply has empty content (finish_reason=length)", e.getMessage());
        stop();
        e = assertThrows(LlmUnavailable.class, () -> llm(200, "{}", body, auth, 1500).complete(List.of(new Message("user", "x"))));
        assertTrue(e.getMessage().contains("timed out"), e.getMessage());
        stop();
        OpenAiCompatibleLlm c = llm(200, "{}", body, auth, 0);
        registryValues.put("LLM_BASE_URL", "http://127.0.0.1:" + freePort() + "/v1");
        e = assertThrows(LlmUnavailable.class, () -> c.complete(List.of(new Message("user", "x"))));
        assertTrue(e.getMessage().startsWith("LLM unreachable"), e.getMessage());
        registryValues.put("LLM_API_KEY", null);
        e = assertThrows(LlmUnavailable.class, () -> c.complete(List.of(new Message("user", "x"))));
        assertEquals("LLM_API_KEY is not set in secret-registry-service (set it: scripts/registry.sh set LLM_API_KEY)", e.getMessage());
        assertFalse(e.getMessage().contains("sk-test"));
    }

    @Test
    void searchServiceClient() throws Exception {
        search = CteServer.start("127.0.0.1", 0, MAX, (f, send) -> {
            String q = (String) f.payload().get("query");
            if (q.equals("fail")) {
                send.accept(new Frame(MessageType.ERROR, f.requestId(), Map.of("code", "unavailable", "message", "GEMINI_API_KEY is not set")));
            } else {
                send.accept(new Frame(MessageType.SEARCH_RES, f.requestId(), Map.of("text", "kết quả " + q,
                        "sources", List.of(Map.of("title", "W", "url", "https://w.org"), Map.of("title", "bad", "url", "javascript:x")))));
            }
        });
        SearchServiceClient c = new SearchServiceClient("127.0.0.1", search.port(), Duration.ofSeconds(2), MAX);
        WebResult r = c.search("Lê Lợi");
        assertEquals("kết quả Lê Lợi", r.text());
        assertEquals(List.of(new Source("W", "https://w.org")), r.sources());
        ToolFailure e = assertThrows(ToolFailure.class, () -> c.search("fail"));
        assertTrue(e.getMessage().contains("unavailable") && e.getMessage().contains("GEMINI_API_KEY"));
    }
}
