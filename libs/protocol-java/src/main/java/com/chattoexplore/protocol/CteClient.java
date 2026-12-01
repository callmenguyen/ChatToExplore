package com.chattoexplore.protocol;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.function.Consumer;

/** Synchronous TCP client helpers for CTE1 request/response and streaming flows. */
public final class CteClient {

    private CteClient() {}

    public static Frame request(String host, int port, Frame frame, int maxPayload, Duration timeout)
            throws ProtocolException {
        byte[] wire = FrameCodec.encode(frame, maxPayload);
        int timeoutMs = Math.toIntExact(Math.max(1L, timeout.toMillis()));
        try (Socket socket = connectAndSend(host, port, wire, timeoutMs);
                InputStream in = socket.getInputStream()) {
            Frame reply = FrameCodec.read(in, maxPayload);
            if (reply == null) {
                throw new ProtocolException("truncated", "Connection closed before reply");
            }
            return reply;
        } catch (SocketTimeoutException e) {
            throw new ProtocolException("timeout", "Read timed out", e);
        } catch (IOException e) {
            throw new ProtocolException("unavailable", "Connection failed: " + e.getMessage(), e);
        }
    }

    public static void stream(
            String host,
            int port,
            Frame frame,
            int maxPayload,
            Duration timeout,
            Consumer<Frame> onFrame)
            throws ProtocolException {
        byte[] wire = FrameCodec.encode(frame, maxPayload);
        int timeoutMs = Math.toIntExact(Math.max(1L, timeout.toMillis()));
        try (Socket socket = connectAndSend(host, port, wire, timeoutMs);
                InputStream in = socket.getInputStream()) {
            while (true) {
                Frame reply = FrameCodec.read(in, maxPayload);
                if (reply == null) {
                    throw new ProtocolException("truncated", "Stream ended before CHAT_DONE or ERROR");
                }
                onFrame.accept(reply);
                if (reply.type() == MessageType.CHAT_DONE || reply.type() == MessageType.ERROR) {
                    break;
                }
            }
        } catch (SocketTimeoutException e) {
            throw new ProtocolException("timeout", "Read timed out", e);
        } catch (IOException e) {
            throw new ProtocolException("unavailable", "Connection failed: " + e.getMessage(), e);
        }
    }

    private static Socket connectAndSend(String host, int port, byte[] wire, int timeoutMs)
            throws ProtocolException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            socket.setSoTimeout(timeoutMs);
            OutputStream out = socket.getOutputStream();
            out.write(wire);
            out.flush();
            return socket;
        } catch (SocketTimeoutException e) {
            closeQuietly(socket);
            throw new ProtocolException("timeout", "Connect/send timed out", e);
        } catch (IOException e) {
            closeQuietly(socket);
            throw new ProtocolException("unavailable", "Connect/send failed: " + e.getMessage(), e);
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
