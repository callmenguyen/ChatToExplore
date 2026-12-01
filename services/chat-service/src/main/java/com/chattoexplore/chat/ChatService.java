package com.chattoexplore.chat;

import com.chattoexplore.chat.AgentApi.*;
import com.chattoexplore.protocol.CteServer;
import com.chattoexplore.protocol.Frame;
import com.chattoexplore.protocol.MessageType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * CHAT_SUBMIT → CHAT_EVENT* → CHAT_DONE | ERROR (docs/protocol.md §3). Requests wait in a bounded BlockingQueue and
 * one worker thread runs them, so the LLM sees one call at a time (intentional, CLAUDE.md). One request per user.
 */
public final class ChatService implements CteServer.Handler, AutoCloseable {

    public static final String MSG_BUSY = "Hệ thống đang bận, vui lòng thử lại";
    public static final String MSG_IN_FLIGHT = "Bạn đang có một câu hỏi chưa trả lời xong";

    @FunctionalInterface
    public interface Runner {
        Answer run(String question, List<Message> history, Listener listener) throws AgentFailure;
    }

    private static final Logger LOG = Logger.getLogger(ChatService.class.getName());

    private record Job(UUID requestId, String username, String question, List<Message> history, Consumer<Frame> send, CountDownLatch done) {}

    private final Runner agent;
    private final BlockingQueue<Job> queue;
    private final int historyTurns;
    private final int maxQuestionChars;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private final Thread worker;
    private volatile boolean closed;

    public ChatService(Runner agent, int queueCapacity, int historyTurns, int maxQuestionChars) {
        this.agent = agent;
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
        this.historyTurns = historyTurns;
        this.maxQuestionChars = maxQuestionChars;
        this.worker = Thread.ofPlatform().name("chat-worker").unstarted(this::work);
    }

    public ChatService start() {
        worker.start();
        return this;
    }

    @Override
    public void handle(Frame frame, Consumer<Frame> send) throws InterruptedException {
        UUID id = frame.requestId();
        if (frame.type() != MessageType.CHAT_SUBMIT) {
            send.accept(error(id, "bad_request", "unsupported message type: " + frame.type()));
            return;
        }
        Map<String, Object> p = frame.payload();
        if (!(p.get("username") instanceof String user) || user.isBlank()) {
            send.accept(error(id, "bad_request", "missing required field: username"));
            return;
        }
        if (!(p.get("text") instanceof String text) || text.isBlank()) {
            send.accept(error(id, "bad_request", "missing required field: text"));
            return;
        }
        if (text.length() > maxQuestionChars) {
            send.accept(error(id, "bad_request", "text longer than " + maxQuestionChars + " characters"));
            return;
        }
        List<Message> history = history(p.get("history"));
        if (history == null) {
            send.accept(error(id, "bad_request", "history must be a list of {role: user|assistant, content: str}"));
            return;
        }
        if (!inFlight.add(user)) {
            send.accept(error(id, "in_flight", MSG_IN_FLIGHT));
            return;
        }
        Job job = new Job(id, user, text.strip(), history, send, new CountDownLatch(1));
        if (closed || !queue.offer(job)) {
            inFlight.remove(user);
            send.accept(error(id, "busy", MSG_BUSY));
            return;
        }
        job.done().await(); // keep the connection until the worker has answered
    }

    private List<Message> history(Object raw) {
        if (!(raw instanceof List<?> list)) return null;
        List<Message> out = new ArrayList<>();
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> m) || !(m.get("content") instanceof String c)
                    || !("user".equals(m.get("role")) || "assistant".equals(m.get("role")))) {
                return null;
            }
            out.add(new Message((String) m.get("role"), c));
        }
        int keep = historyTurns * 2;
        return out.size() > keep ? List.copyOf(out.subList(out.size() - keep, out.size())) : out;
    }

    private void work() {
        while (!closed) {
            Job job;
            try {
                job = queue.take();
            } catch (InterruptedException e) {
                break;
            }
            Sender out = new Sender(job);
            try {
                Answer a = agent.run(job.question(), job.history(), new Listener() {
                    @Override
                    public void status(String text) {
                        out.send(new Frame(MessageType.CHAT_EVENT, job.requestId(), Map.of("event", "status", "text", text)));
                    }

                    @Override
                    public void scrollTo(long figureId, Integer anchorYear) {
                        Map<String, Object> p = new HashMap<>();
                        p.put("event", "action");
                        p.put("type", "scroll_to");
                        p.put("figureId", figureId);
                        p.put("anchorYear", anchorYear);
                        out.send(new Frame(MessageType.CHAT_EVENT, job.requestId(), p));
                    }
                });
                out.send(new Frame(MessageType.CHAT_DONE, job.requestId(), Map.of("markdown", a.markdown(),
                        "sources", a.sources().stream().map(s -> Map.of("title", s.title(), "url", s.url())).toList())));
            } catch (AgentFailure f) {
                out.send(error(job.requestId(), f.code(), f.getMessage()));
            } catch (RuntimeException e) {
                LOG.log(Level.SEVERE, "Chat request " + job.requestId() + " failed", e);
                out.send(error(job.requestId(), "internal", "internal server error"));
            } finally {
                inFlight.remove(job.username());
                job.done().countDown();
            }
        }
    }

    /** Sends to the waiting connection; once the client is gone the rest of the request runs silently. */
    private static final class Sender {
        private final Job job;
        private boolean gone;

        Sender(Job job) {
            this.job = job;
        }

        void send(Frame f) {
            if (gone) return;
            try {
                job.send().accept(f);
            } catch (RuntimeException e) {
                gone = true;
                LOG.info("Client of chat request " + job.requestId() + " disconnected");
            }
        }
    }

    private static Frame error(UUID id, String code, String message) {
        return new Frame(MessageType.ERROR, id, Map.of("code", code, "message", message));
    }

    @Override
    public void close() {
        closed = true;
        worker.interrupt();
        for (Job j; (j = queue.poll()) != null; ) {
            new Sender(j).send(error(j.requestId(), "unavailable", Agent.MSG_UNAVAILABLE));
            inFlight.remove(j.username());
            j.done().countDown();
        }
    }
}
