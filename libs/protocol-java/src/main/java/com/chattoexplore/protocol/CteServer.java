package com.chattoexplore.protocol;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Virtual-thread-per-connection TCP server for CTE1 frames. */
public final class CteServer implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(CteServer.class.getName());

    @FunctionalInterface
    public interface Handler {
        void handle(Frame frame, Consumer<Frame> send) throws Exception;
    }

    private final ServerSocket serverSocket;
    private final int maxPayload;
    private final Handler handler;
    private final Thread acceptThread;
    private volatile boolean closed;

    private CteServer(ServerSocket serverSocket, int maxPayload, Handler handler) {
        this.serverSocket = serverSocket;
        this.maxPayload = maxPayload;
        this.handler = handler;
        this.acceptThread = Thread.ofVirtual().name("cte1-accept").start(this::acceptLoop);
    }

    public static CteServer start(String host, int port, int maxPayload, Handler handler) throws IOException {
        ServerSocket ss = new ServerSocket(port, 128, InetAddress.getByName(host));
        return new CteServer(ss, maxPayload, handler);
    }

    public int port() {
        return serverSocket.getLocalPort();
    }

    private void acceptLoop() {
        while (!closed) {
            try {
                Socket conn = serverSocket.accept();
                Thread.ofVirtual().name("cte1-conn").start(() -> serveConnection(conn));
            } catch (IOException e) {
                if (closed) {
                    break;
                }
                LOG.log(Level.WARNING, "Accept failed", e);
            }
        }
    }

    private void serveConnection(Socket conn) {
        try (Socket socket = conn;
                InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream()) {
            Object writeLock = new Object();
            Consumer<Frame> send = outFrame -> {
                try {
                    byte[] bytes = FrameCodec.encode(outFrame, maxPayload);
                    synchronized (writeLock) {
                        out.write(bytes);
                        out.flush();
                    }
                } catch (ProtocolException e) {
                    throw new IllegalStateException("Failed to encode outgoing frame: " + e.code(), e);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            };

            while (!closed) {
                Frame frame;
                try {
                    frame = FrameCodec.read(in, maxPayload);
                } catch (ProtocolException e) {
                    if (!"truncated".equals(e.code())) {
                        UUID rid = e.requestId() != null ? e.requestId() : FrameCodec.ZERO_UUID;
                        trySendError(send, rid, e.code(), e.getMessage());
                        drainAvailable(in);
                    }
                    break;
                }

                if (frame == null) {
                    break;
                }

                if (frame.type() == MessageType.PING) {
                    send.accept(new Frame(MessageType.PONG, frame.requestId(), Map.of()));
                    continue;
                }

                try {
                    handler.handle(frame, send);
                } catch (Exception e) {
                    LOG.log(Level.WARNING, "Unhandled exception in CTE1 handler for " + frame.requestId(), e);
                    trySendError(send, frame.requestId(), "internal", "internal server error");
                    break;
                }
            }
        } catch (IOException | UncheckedIOException e) {
            if (!closed) {
                LOG.log(Level.FINE, "Connection closed", e);
            }
        }
    }

    private static void drainAvailable(InputStream in) {
        try {
            byte[] buf = new byte[256];
            while (in.available() > 0) {
                if (in.read(buf) <= 0) {
                    break;
                }
            }
        } catch (IOException ignored) {
        }
    }

    private static void trySendError(Consumer<Frame> send, UUID requestId, String code, String message) {
        try {
            send.accept(new Frame(
                    MessageType.ERROR,
                    requestId,
                    Map.of("code", code, "message", message != null ? message : code)));
        } catch (RuntimeException ignored) {
            // Client already disconnected
        }
    }

    @Override
    public void close() throws IOException {
        if (!closed) {
            closed = true;
            serverSocket.close();
            try {
                acceptThread.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
