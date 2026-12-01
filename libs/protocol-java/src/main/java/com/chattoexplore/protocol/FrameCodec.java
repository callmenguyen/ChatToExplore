package com.chattoexplore.protocol;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.msgpack.core.MessageBufferPacker;
import org.msgpack.core.MessagePack;
import org.msgpack.core.MessagePackException;
import org.msgpack.core.MessageUnpacker;
import org.msgpack.value.ValueType;

/** Canonical CTE1 wire encoder and streaming decoder. */
public final class FrameCodec {

    private static final byte[] MAGIC = {'C', 'T', 'E', '1'};
    private static final byte VERSION = 1;
    private static final int HEADER_SIZE = 27;
    static final UUID ZERO_UUID = new UUID(0L, 0L);

    private static final Comparator<Map.Entry<String, Object>> UTF8_KEY_ORDER =
            (a, b) -> Arrays.compareUnsigned(
                    a.getKey().getBytes(StandardCharsets.UTF_8),
                    b.getKey().getBytes(StandardCharsets.UTF_8));

    private FrameCodec() {}

    public static byte[] encode(Frame frame, int maxPayload) throws ProtocolException {
        byte[] body;
        try (MessageBufferPacker packer = MessagePack.newDefaultBufferPacker()) {
            packMap(packer, frame.payload());
            body = packer.toByteArray();
        } catch (ProtocolException e) {
            throw e;
        } catch (IOException e) {
            throw new ProtocolException("bad_payload", "Failed to pack payload", e);
        }

        if (body.length > maxPayload) {
            throw new ProtocolException(
                    "too_large", "Payload length " + body.length + " exceeds " + maxPayload);
        }

        ByteBuffer buf = ByteBuffer.allocate(HEADER_SIZE + body.length);
        buf.put(MAGIC);
        buf.put(VERSION);
        buf.put((byte) frame.type().code());
        buf.put((byte) 0);
        buf.putLong(frame.requestId().getMostSignificantBits());
        buf.putLong(frame.requestId().getLeastSignificantBits());
        buf.putInt(body.length);
        buf.put(body);
        return buf.array();
    }

    public static Frame read(InputStream in, int maxPayload) throws ProtocolException, IOException {
        byte[] hdr = readExact(in, HEADER_SIZE, true);
        if (hdr == null) {
            return null;
        }

        for (int i = 0; i < MAGIC.length; i++) {
            if (hdr[i] != MAGIC[i]) {
                throw new ProtocolException("bad_magic", "Invalid magic bytes", ZERO_UUID);
            }
        }
        if (hdr[4] != VERSION) {
            throw new ProtocolException("bad_version", "Unsupported version: " + (hdr[4] & 0xFF), ZERO_UUID);
        }

        int typeCode = hdr[5] & 0xFF;
        if (hdr[6] != 0) {
            throw new ProtocolException("bad_flags", "Non-zero flags: " + (hdr[6] & 0xFF), ZERO_UUID);
        }

        ByteBuffer bb = ByteBuffer.wrap(hdr);
        UUID requestId = new UUID(bb.getLong(7), bb.getLong(15));
        long length = Integer.toUnsignedLong(bb.getInt(23));

        MessageType type;
        try {
            type = MessageType.fromCode(typeCode);
        } catch (ProtocolException e) {
            throw new ProtocolException(e.code(), e.getMessage(), requestId, e);
        }

        if (length > maxPayload) {
            throw new ProtocolException(
                    "too_large", "Payload length " + length + " exceeds " + maxPayload, requestId);
        }
        if (length == 0) {
            throw new ProtocolException("bad_payload", "Empty payload", requestId);
        }

        byte[] body = readExact(in, (int) length, false);
        try (MessageUnpacker unpacker = MessagePack.newDefaultUnpacker(body)) {
            if (!unpacker.hasNext() || unpacker.getNextFormat().getValueType() != ValueType.MAP) {
                throw new ProtocolException("bad_payload", "Payload must be a MessagePack map", requestId);
            }
            Map<String, Object> payload = unpackMap(unpacker, requestId);
            if (unpacker.hasNext()) {
                throw new ProtocolException("bad_payload", "Trailing bytes in payload", requestId);
            }
            return new Frame(type, requestId, payload);
        } catch (ProtocolException e) {
            throw e;
        } catch (MessagePackException e) {
            throw new ProtocolException("bad_payload", "Invalid MessagePack payload: " + e.getMessage(), requestId, e);
        }
    }

    private static byte[] readExact(InputStream in, int len, boolean allowCleanEof)
            throws IOException, ProtocolException {
        byte[] buf = new byte[len];
        int offset = 0;
        while (offset < len) {
            int n = in.read(buf, offset, len - offset);
            if (n == -1) {
                if (allowCleanEof && offset == 0) {
                    return null;
                }
                throw new ProtocolException("truncated", "Unexpected EOF while reading frame");
            }
            offset += n;
        }
        return buf;
    }

    private static void packMap(MessageBufferPacker packer, Map<?, ?> map)
            throws IOException, ProtocolException {
        List<Map.Entry<String, Object>> entries = new ArrayList<>(map.size());
        for (Map.Entry<?, ?> e : map.entrySet()) {
            if (!(e.getKey() instanceof String key)) {
                throw new ProtocolException("bad_payload", "Map keys must be strings");
            }
            entries.add(Map.entry(key, e.getValue() == null ? NULL_SENTINEL : e.getValue()));
        }
        entries.sort(UTF8_KEY_ORDER);
        packer.packMapHeader(entries.size());
        for (Map.Entry<String, Object> e : entries) {
            packer.packString(e.getKey());
            Object v = e.getValue() == NULL_SENTINEL ? null : e.getValue();
            packValue(packer, v);
        }
    }

    private static final Object NULL_SENTINEL = new Object();

    private static void packValue(MessageBufferPacker packer, Object val)
            throws IOException, ProtocolException {
        switch (val) {
            case null -> packer.packNil();
            case String s -> packer.packString(s);
            case Long l -> packer.packLong(l);
            case Integer i -> packer.packLong(i.longValue());
            case Boolean b -> packer.packBoolean(b);
            case byte[] bytes -> {
                packer.packBinaryHeader(bytes.length);
                packer.writePayload(bytes);
            }
            case List<?> list -> {
                packer.packArrayHeader(list.size());
                for (Object item : list) {
                    packValue(packer, item);
                }
            }
            case Map<?, ?> map -> packMap(packer, map);
            default -> throw new ProtocolException(
                    "bad_payload", "Unsupported payload value type: " + val.getClass().getName());
        }
    }

    private static Map<String, Object> unpackMap(MessageUnpacker unpacker, UUID requestId)
            throws IOException, ProtocolException {
        int size = unpacker.unpackMapHeader();
        Map<String, Object> map = new LinkedHashMap<>(size);
        for (int i = 0; i < size; i++) {
            if (!unpacker.hasNext() || unpacker.getNextFormat().getValueType() != ValueType.STRING) {
                throw new ProtocolException("bad_payload", "Map key must be a string", requestId);
            }
            String key = unpacker.unpackString();
            map.put(key, unpackValue(unpacker, requestId));
        }
        return map;
    }

    private static Object unpackValue(MessageUnpacker unpacker, UUID requestId)
            throws IOException, ProtocolException {
        if (!unpacker.hasNext()) {
            throw new ProtocolException("bad_payload", "Unexpected end of MessagePack value", requestId);
        }
        ValueType vt = unpacker.getNextFormat().getValueType();
        return switch (vt) {
            case NIL -> {
                unpacker.unpackNil();
                yield null;
            }
            case BOOLEAN -> unpacker.unpackBoolean();
            case INTEGER -> unpacker.unpackLong();
            case STRING -> unpacker.unpackString();
            case BINARY -> {
                int len = unpacker.unpackBinaryHeader();
                yield unpacker.readPayload(len);
            }
            case ARRAY -> {
                int len = unpacker.unpackArrayHeader();
                List<Object> list = new ArrayList<>(len);
                for (int i = 0; i < len; i++) {
                    list.add(unpackValue(unpacker, requestId));
                }
                yield list;
            }
            case MAP -> unpackMap(unpacker, requestId);
            default -> throw new ProtocolException("bad_payload", "Unsupported MessagePack type: " + vt, requestId);
        };
    }
}
