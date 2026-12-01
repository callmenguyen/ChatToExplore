package com.chattoexplore.protocol;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Acceptance tests for the Java CTE1 codec, server and client (docs/protocol.md, Platform PF-12). */
class AcceptanceTest {

    static final JsonNode VECTORS = load();
    static final int MAX = VECTORS.get("maxPayload").asInt();
    static final HexFormat HEX = HexFormat.of();
    static final UUID RID = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");

    static JsonNode load() {
        try {
            return new ObjectMapper().readTree(Files.readString(Path.of("..", "protocol-test-vectors", "vectors.json")));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** JSON vector payload -> Java payload: integers as Long, {"$bin": hex} as byte[]. */
    static Object fromJson(JsonNode n) {
        if (n.isObject()) {
            if (n.size() == 1 && n.has("$bin")) {
                return HEX.parseHex(n.get("$bin").asText());
            }
            Map<String, Object> m = new LinkedHashMap<>();
            n.fields().forEachRemaining(e -> m.put(e.getKey(), fromJson(e.getValue())));
            return m;
        }
        if (n.isArray()) {
            List<Object> l = new ArrayList<>();
            n.forEach(x -> l.add(fromJson(x)));
            return l;
        }
        if (n.isIntegralNumber()) return n.asLong();
        if (n.isBoolean()) return n.asBoolean();
        if (n.isNull()) return null;
        return n.asText();
    }

    /** Comparable form: byte[] -> "bin:<hex>", maps compared regardless of order. */
    static Object comparable(Object o) {
        if (o instanceof byte[] b) return "bin:" + HEX.formatHex(b);
        if (o instanceof Map<?, ?> m) {
            Map<Object, Object> out = new java.util.TreeMap<>();
            m.forEach((k, v) -> out.put(k, comparable(v)));
            return out;
        }
        if (o instanceof List<?> l) return l.stream().map(AcceptanceTest::comparable).toList();
        if (o instanceof Integer i) return i.longValue();
        return o;
    }

    @SuppressWarnings("unchecked")
    static Frame frameOf(JsonNode v) {
        return new Frame(MessageType.fromCode(v.get("type").asInt()), UUID.fromString(v.get("requestId").asText()),
                (Map<String, Object>) fromJson(v.get("payload")));
    }

    static Stream<JsonNode> valid() {
        List<JsonNode> l = new ArrayList<>();
        VECTORS.get("valid").forEach(l::add);
        return l.stream();
    }

    static Stream<JsonNode> invalid() {
        List<JsonNode> l = new ArrayList<>();
        VECTORS.get("invalid").forEach(l::add);
        return l.stream();
    }

    static byte[] hexOf(String name) {
        for (JsonNode v : VECTORS.get("invalid")) {
            if (v.get("name").asText().equals(name)) return HEX.parseHex(v.get("hex").asText());
        }
        throw new IllegalArgumentException(name);
    }

    @ParameterizedTest(name = "encode {0}")
    @MethodSource("valid")
    void encodeMatchesVector(JsonNode v) throws Exception {
        assertEquals(v.get("hex").asText(), HEX.formatHex(FrameCodec.encode(frameOf(v), MAX)), v.get("name").asText());
    }

    @ParameterizedTest(name = "decode {0}")
    @MethodSource("valid")
    void decodeMatchesVector(JsonNode v) throws Exception {
        Frame got = FrameCodec.read(new ByteArrayInputStream(HEX.parseHex(v.get("hex").asText())), MAX);
        Frame want = frameOf(v);
        assertEquals(want.type(), got.type());
        assertEquals(want.requestId(), got.requestId());
        assertEquals(comparable(want.payload()), comparable(got.payload()), v.get("name").asText());
    }

    @ParameterizedTest(name = "invalid {0}")
    @MethodSource("invalid")
    void invalidVectorRaisesCode(JsonNode v) {
        ProtocolException e = assertThrows(ProtocolException.class,
                () -> FrameCodec.read(new ByteArrayInputStream(HEX.parseHex(v.get("hex").asText())), MAX));
        assertEquals(v.get("error").asText(), e.code(), v.get("name").asText());
    }

    @Test
    void cleanEofReturnsNull() throws Exception {
        assertNull(FrameCodec.read(new ByteArrayInputStream(new byte[0]), MAX));
    }

    @Test
    void encodeAcceptsIntegerAndLongIdentically() throws Exception {
        Frame a = new Frame(MessageType.CHAT_EVENT, RID, Map.of("event", "action", "type", "scroll_to", "figureId", 42, "anchorYear", -2524));
        Frame b = new Frame(MessageType.CHAT_EVENT, RID, Map.of("event", "action", "type", "scroll_to", "figureId", 42L, "anchorYear", -2524L));
        assertArrayEquals(FrameCodec.encode(a, MAX), FrameCodec.encode(b, MAX));
    }

    @Test
    void encodeRejectsOversizePayload() {
        Frame big = new Frame(MessageType.SEARCH_REQ, RID, Map.of("query", "x".repeat(MAX + 10)));
        ProtocolException e = assertThrows(ProtocolException.class, () -> FrameCodec.encode(big, MAX));
        assertEquals("too_large", e.code());
    }

    @Test
    void unknownTypeCodeIsRejected() {
        ProtocolException e = assertThrows(ProtocolException.class, () -> MessageType.fromCode(0x7F));
        assertEquals("unknown_type", e.code());
    }

    // ---- server / client (PF-12) ----

    CteServer server;

    @BeforeEach
    void startServer() throws Exception {
        server = CteServer.start("127.0.0.1", 0, MAX, (frame, send) -> {
            switch (frame.type()) {
                case SEARCH_REQ -> {
                    String q = (String) frame.payload().get("query");
                    if (q.equals("boom")) throw new IllegalStateException("handler failed");
                    send.accept(new Frame(MessageType.SEARCH_RES, frame.requestId(), Map.of("text", q.toUpperCase(), "sources", List.of())));
                }
                case CHAT_SUBMIT -> {
                    send.accept(new Frame(MessageType.CHAT_EVENT, frame.requestId(), Map.of("event", "status", "text", "1")));
                    send.accept(new Frame(MessageType.CHAT_EVENT, frame.requestId(), Map.of("event", "status", "text", "2")));
                    send.accept(new Frame(MessageType.CHAT_DONE, frame.requestId(), Map.of("markdown", "done", "sources", List.of())));
                }
                default -> throw new IllegalStateException("unexpected " + frame.type());
            }
        });
    }

    @AfterEach
    void stopServer() throws Exception {
        server.close();
    }

    Frame ping() throws Exception {
        return CteClient.request("127.0.0.1", server.port(), new Frame(MessageType.PING, RID, Map.of()), MAX, Duration.ofSeconds(5));
    }

    @ParameterizedTest(name = "bad frame {0}")
    @ValueSource(strings = {"bad_magic", "bad_version", "unknown_type", "too_large", "payload_is_array"})
    void badFrameGetsErrorThenCloseAndServerSurvives(String name) throws Exception {
        String expected = invalid().filter(v -> v.get("name").asText().equals(name)).findFirst().orElseThrow().get("error").asText();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", server.port()), 5000);
            s.setSoTimeout(5000);
            OutputStream out = s.getOutputStream();
            out.write(hexOf(name));
            out.flush();
            InputStream in = s.getInputStream();
            Frame reply = FrameCodec.read(in, MAX);
            assertEquals(MessageType.ERROR, reply.type());
            assertEquals(expected, reply.payload().get("code"));
            assertEquals(-1, in.read(), "server must close the connection");
        }
        Frame pong = ping();
        assertEquals(MessageType.PONG, pong.type());
        assertEquals(RID, pong.requestId());
    }

    @Test
    void requestResponse() throws Exception {
        Frame res = CteClient.request("127.0.0.1", server.port(), new Frame(MessageType.SEARCH_REQ, RID, Map.of("query", "lê lợi")), MAX, Duration.ofSeconds(5));
        assertEquals(MessageType.SEARCH_RES, res.type());
        assertEquals(RID, res.requestId());
        assertEquals("LÊ LỢI", res.payload().get("text"));
    }

    @Test
    void handlerExceptionBecomesInternalError() throws Exception {
        Frame res = CteClient.request("127.0.0.1", server.port(), new Frame(MessageType.SEARCH_REQ, RID, Map.of("query", "boom")), MAX, Duration.ofSeconds(5));
        assertEquals(MessageType.ERROR, res.type());
        assertEquals("internal", res.payload().get("code"));
        assertEquals(RID, res.requestId());
        assertEquals(MessageType.PONG, ping().type());
    }

    @Test
    void streamDeliversEventsUntilDone() throws Exception {
        List<Frame> got = new ArrayList<>();
        CteClient.stream("127.0.0.1", server.port(),
                new Frame(MessageType.CHAT_SUBMIT, RID, Map.of("username", "a", "text", "hi", "history", List.of())), MAX, Duration.ofSeconds(5), got::add);
        assertEquals(List.of(MessageType.CHAT_EVENT, MessageType.CHAT_EVENT, MessageType.CHAT_DONE), got.stream().map(Frame::type).toList());
        got.forEach(f -> assertEquals(RID, f.requestId()));
    }

    @Test
    void clientTimeoutRaisesTimeout() throws Exception {
        try (ServerSocket silent = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            ProtocolException e = assertThrows(ProtocolException.class, () -> CteClient.request("127.0.0.1", silent.getLocalPort(),
                    new Frame(MessageType.PING, RID, Map.of()), MAX, Duration.ofMillis(500)));
            assertEquals("timeout", e.code());
        }
    }

    @Test
    void connectionRefusedRaisesUnavailable() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        int p = port;
        ProtocolException e = assertThrows(ProtocolException.class, () -> CteClient.request("127.0.0.1", p,
                new Frame(MessageType.PING, RID, Map.of()), MAX, Duration.ofSeconds(1)));
        assertEquals("unavailable", e.code());
    }
}
