package com.chattoexplore.chat;

import static org.junit.jupiter.api.Assertions.*;

import com.chattoexplore.chat.AgentApi.*;
import com.chattoexplore.protocol.CteClient;
import com.chattoexplore.protocol.CteServer;
import com.chattoexplore.protocol.Frame;
import com.chattoexplore.protocol.MessageType;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Queue + single worker over a real CTE1 server (ChatAgent §3.1, CH-09, CH-10). */
class ChatServiceTest {

    static final int MAX = 1 << 20;
    final Map<String, CountDownLatch> gates = new ConcurrentHashMap<>();
    final Map<String, CountDownLatch> started = new ConcurrentHashMap<>();
    final List<List<Message>> histories = Collections.synchronizedList(new ArrayList<>());
    ChatService service;
    CteServer server;

    /** The fake agent waits on gates[question] if present, then answers or fails as the question says. */
    void start(int capacity) throws Exception {
        service = new ChatService((q, history, l) -> {
            histories.add(history);
            started.computeIfAbsent(q, k -> new CountDownLatch(1)).countDown();
            CountDownLatch gate = gates.get(q);
            if (gate != null) {
                try {
                    gate.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            if (q.equals("hỏng")) throw new AgentFailure("unavailable", Agent.MSG_UNAVAILABLE);
            if (q.equals("nổ")) throw new IllegalStateException("bug");
            l.status("Đang tìm trong dữ liệu…");
            l.scrollTo(42, 1228);
            return new Answer("**" + q + "**", List.of(new Source("W", "https://w.org")));
        }, capacity, 2, 100).start();
        server = CteServer.start("127.0.0.1", 0, MAX, service);
    }

    @AfterEach
    void stop() throws Exception {
        gates.values().forEach(CountDownLatch::countDown);
        server.close();
        service.close();
    }

    List<Frame> ask(String user, String text, List<Map<String, Object>> history) {
        List<Frame> frames = new ArrayList<>();
        CteClient.stream("127.0.0.1", server.port(), new Frame(MessageType.CHAT_SUBMIT, UUID.randomUUID(),
                Map.of("username", user, "text", text, "history", history)), MAX, Duration.ofSeconds(10), frames::add);
        return frames;
    }

    CompletableFuture<List<Frame>> askAsync(String user, String text) {
        return CompletableFuture.supplyAsync(() -> ask(user, text, List.of()));
    }

    void awaitStarted(String q) throws Exception {
        assertTrue(started.computeIfAbsent(q, k -> new CountDownLatch(1)).await(5, TimeUnit.SECONDS));
    }

    @Test
    void streamsStatusActionAndDone() throws Exception {
        start(4);
        List<Frame> f = ask("an", "Trần Hưng Đạo là ai?", List.of());
        assertEquals(List.of(MessageType.CHAT_EVENT, MessageType.CHAT_EVENT, MessageType.CHAT_DONE), f.stream().map(Frame::type).toList());
        assertEquals(Map.of("event", "status", "text", "Đang tìm trong dữ liệu…"), f.get(0).payload());
        assertEquals("scroll_to", f.get(1).payload().get("type"));
        assertEquals(42L, f.get(1).payload().get("figureId"));
        assertEquals(1228L, f.get(1).payload().get("anchorYear"));
        assertEquals("**Trần Hưng Đạo là ai?**", f.get(2).payload().get("markdown"));
        assertEquals(List.of(Map.of("title", "W", "url", "https://w.org")), f.get(2).payload().get("sources"));
    }

    @Test
    void historyIsCutToTheLastTurns() throws Exception {
        start(4);
        List<Map<String, Object>> h = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            h.add(Map.of("role", "user", "content", "q" + i));
            h.add(Map.of("role", "assistant", "content", "a" + i));
        }
        ask("an", "tiếp", h);
        assertEquals(List.of("q2", "a2", "q3", "a3"), histories.get(0).stream().map(Message::content).toList());
    }

    @Test
    void ch09SecondRequestOfTheSameUserIsInFlightAndTheFirstIsUnaffected() throws Exception {
        start(4);
        gates.put("chậm", new CountDownLatch(1));
        CompletableFuture<List<Frame>> first = askAsync("an", "chậm");
        awaitStarted("chậm");
        List<Frame> second = ask("an", "nhanh", List.of());
        assertEquals(Map.of("code", "in_flight", "message", ChatService.MSG_IN_FLIGHT), second.get(0).payload());
        CompletableFuture<List<Frame>> other = askAsync("binh", "khác"); // another user queues behind the single worker
        gates.get("chậm").countDown();
        assertEquals(MessageType.CHAT_DONE, first.get(5, TimeUnit.SECONDS).getLast().type());
        assertEquals(MessageType.CHAT_DONE, other.get(5, TimeUnit.SECONDS).getLast().type());
        assertEquals(MessageType.CHAT_DONE, ask("an", "lần nữa", List.of()).getLast().type());
    }

    @Test
    void ch10FullQueueIsBusy() throws Exception {
        start(1);
        gates.put("chậm", new CountDownLatch(1));
        CompletableFuture<List<Frame>> running = askAsync("an", "chậm");
        awaitStarted("chậm");
        CompletableFuture<List<Frame>> queued = askAsync("binh", "đợi");
        Thread.sleep(200); // binh's job is now in the queue (capacity 1)
        List<Frame> busy = ask("cuong", "thêm", List.of());
        assertEquals(Map.of("code", "busy", "message", "Hệ thống đang bận, vui lòng thử lại"), busy.get(0).payload());
        gates.get("chậm").countDown();
        assertEquals(MessageType.CHAT_DONE, running.get(5, TimeUnit.SECONDS).getLast().type());
        assertEquals(MessageType.CHAT_DONE, queued.get(5, TimeUnit.SECONDS).getLast().type());
    }

    @Test
    void failuresEndWithErrorAndTheWorkerKeepsGoing() throws Exception {
        start(4);
        assertEquals(Map.of("code", "unavailable", "message", "Chatbot tạm thời không khả dụng"), ask("an", "hỏng", List.of()).getLast().payload());
        assertEquals("internal", ask("an", "nổ", List.of()).getLast().payload().get("code"));
        assertEquals(MessageType.CHAT_DONE, ask("an", "ổn", List.of()).getLast().type());
    }

    @Test
    void aClientThatLeavesDoesNotStopTheWorker() throws Exception {
        start(4);
        gates.put("bỏ đi", new CountDownLatch(1));
        try (Socket s = new Socket("127.0.0.1", server.port())) {
            s.getOutputStream().write(com.chattoexplore.protocol.FrameCodec.encode(new Frame(MessageType.CHAT_SUBMIT, UUID.randomUUID(),
                    Map.of("username", "an", "text", "bỏ đi", "history", List.of())), MAX));
            awaitStarted("bỏ đi");
        }
        gates.get("bỏ đi").countDown();
        Thread.sleep(200);
        assertEquals(MessageType.CHAT_DONE, ask("an", "còn đó không", List.of()).getLast().type());
    }

    @Test
    void badRequests() throws Exception {
        start(4);
        for (Map<String, Object> p : List.<Map<String, Object>>of(
                Map.of("text", "x", "history", List.of()),
                Map.of("username", "an", "text", " ", "history", List.of()),
                Map.of("username", "an", "text", "x".repeat(101), "history", List.of()),
                Map.of("username", "an", "text", "x", "history", List.of(Map.of("role", "system", "content", "x"))),
                Map.of("username", "an", "text", "x"))) {
            Frame r = CteClient.request("127.0.0.1", server.port(), new Frame(MessageType.CHAT_SUBMIT, UUID.randomUUID(), p), MAX, Duration.ofSeconds(5));
            assertEquals("bad_request", r.payload().get("code"), p.toString());
        }
    }
}
