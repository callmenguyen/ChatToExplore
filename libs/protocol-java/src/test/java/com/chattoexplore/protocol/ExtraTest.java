package com.chattoexplore.protocol;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ExtraTest {

    private static final int MAX = 1024;
    private static final UUID RID = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");

    @Test
    void canonicalKeyOrderingAndNestedMaps() {
        Map<String, Object> m1 = new LinkedHashMap<>();
        m1.put("đ", true);
        m1.put("b", Map.of("z", 1, "a", 2));
        m1.put("a", "ok");

        Map<String, Object> m2 = new LinkedHashMap<>();
        m2.put("a", "ok");
        m2.put("b", Map.of("a", 2L, "z", 1L));
        m2.put("đ", true);

        assertArrayEquals(
                FrameCodec.encode(new Frame(MessageType.CHAT_EVENT, RID, m1), MAX),
                FrameCodec.encode(new Frame(MessageType.CHAT_EVENT, RID, m2), MAX));
    }

    @Test
    void decodedIntegersAreLongAndMapsPreserveOrder() throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("z", 1);
        payload.put("a", 2);
        byte[] wire = FrameCodec.encode(new Frame(MessageType.CHAT_EVENT, RID, payload), MAX);

        Frame decoded = FrameCodec.read(new ByteArrayInputStream(wire), MAX);
        assertEquals(List.of("a", "z"), new ArrayList<>(decoded.payload().keySet()));
        assertInstanceOf(Long.class, decoded.payload().get("a"));
        assertInstanceOf(Long.class, decoded.payload().get("z"));
    }

    @Test
    void encodeRejectsUnsupportedPayloadValue() {
        ProtocolException e = assertThrows(
                ProtocolException.class,
                () -> FrameCodec.encode(new Frame(MessageType.SEARCH_REQ, RID, Map.of("bad", 1.5)), MAX));
        assertEquals("bad_payload", e.code());
    }

    @Test
    void sequentialRequestsOnSingleConnection() throws Exception {
        try (CteServer server = CteServer.start("127.0.0.1", 0, MAX, (frame, send) ->
                send.accept(new Frame(MessageType.SEARCH_RES, frame.requestId(),
                        Map.of("text", frame.payload().get("query"), "sources", List.of()))))) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", server.port()), 5000);
                s.setSoTimeout(5000);
                OutputStream out = s.getOutputStream();
                InputStream in = s.getInputStream();

                out.write(FrameCodec.encode(new Frame(MessageType.PING, RID, Map.of()), MAX));
                out.flush();
                assertEquals(MessageType.PONG, FrameCodec.read(in, MAX).type());

                out.write(FrameCodec.encode(new Frame(MessageType.SEARCH_REQ, RID, Map.of("query", "hi")), MAX));
                out.flush();
                Frame res = FrameCodec.read(in, MAX);
                assertEquals(MessageType.SEARCH_RES, res.type());
                assertEquals("hi", res.payload().get("text"));
            }
        }
    }

    @Test
    void streamStopsAtErrorFrame() throws Exception {
        try (CteServer server = CteServer.start("127.0.0.1", 0, MAX, (frame, send) -> {
            send.accept(new Frame(MessageType.CHAT_EVENT, frame.requestId(), Map.of("event", "status", "text", "1")));
            send.accept(new Frame(MessageType.ERROR, frame.requestId(), Map.of("code", "busy", "message", "full")));
        })) {
            List<Frame> got = new ArrayList<>();
            CteClient.stream("127.0.0.1", server.port(),
                    new Frame(MessageType.CHAT_SUBMIT, RID, Map.of()), MAX, Duration.ofSeconds(5), got::add);
            assertEquals(List.of(MessageType.CHAT_EVENT, MessageType.ERROR), got.stream().map(Frame::type).toList());
        }
    }
}
