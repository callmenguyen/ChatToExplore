package com.chattoexplore.chat;

import com.chattoexplore.chat.AgentApi.ToolFailure;
import com.chattoexplore.protocol.CteClient;
import com.chattoexplore.protocol.Frame;
import com.chattoexplore.protocol.MessageType;
import com.chattoexplore.protocol.ProtocolException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Query embedding through embedding-service (EMBED_REQ → one little-endian float32 vector). */
public final class EmbeddingClient implements FigureIndex.Embedder {

    private final String host;
    private final int port;
    private final Duration timeout;
    private final int maxPayload;
    private final String model;

    public EmbeddingClient(String host, int port, Duration timeout, int maxPayload, String model) {
        this.host = host;
        this.port = port;
        this.timeout = timeout;
        this.maxPayload = maxPayload;
        this.model = model;
    }

    @Override
    public float[] embed(String text) throws ToolFailure {
        Frame reply;
        try {
            reply = CteClient.request(host, port, new Frame(MessageType.EMBED_REQ, UUID.randomUUID(), Map.of("texts", List.of(text))), maxPayload, timeout);
        } catch (ProtocolException e) {
            throw new ToolFailure("embedding-service " + e.code() + " at " + host + ":" + port);
        }
        if (reply.type() == MessageType.ERROR) {
            throw new ToolFailure("embedding-service: " + reply.payload().get("code") + ": " + reply.payload().get("message"));
        }
        if (reply.type() != MessageType.EMBED_RES || !model.equals(reply.payload().get("model"))
                || !(reply.payload().get("vectors") instanceof List<?> vs) || vs.size() != 1 || !(vs.get(0) instanceof byte[] bytes)) {
            throw new ToolFailure("embedding-service: unexpected reply (model must be " + model + ")");
        }
        return decode(bytes);
    }

    static float[] decode(byte[] bytes) {
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] v = new float[bytes.length / 4];
        buf.asFloatBuffer().get(v);
        return v;
    }
}
