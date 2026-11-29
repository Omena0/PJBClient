package com.pyjavabridge.client.net;

import org.msgpack.core.MessagePack;
import org.msgpack.core.MessagePacker;
import org.msgpack.core.MessageUnpacker;
import org.msgpack.core.MessageFormat;
import org.msgpack.core.buffer.ArrayBufferOutput;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class FrameCodec {
    public static final int MAGIC = 0x504A;
    public static final int PROTOCOL_VERSION = 1;

    private FrameCodec() {
    }

    public record Frame(int protocolVersion, int packetType, int flags, int requestId, Map<String, Object> body) {
    }

    public static byte[] encode(int packetType, int flags, int requestId, Map<String, Object> body) throws IOException {
        byte[] encodedBody = encodeBody(body == null ? Map.of() : body);
        ByteBuffer buffer = ByteBuffer.allocate(2 + 1 + 1 + 2 + 4 + 4 + encodedBody.length)
                .order(ByteOrder.BIG_ENDIAN);
        buffer.putShort((short) MAGIC);
        buffer.put((byte) PROTOCOL_VERSION);
        buffer.put((byte) packetType);
        buffer.putShort((short) flags);
        buffer.putInt(requestId);
        buffer.putInt(encodedBody.length);
        buffer.put(encodedBody);
        return buffer.array();
    }

    public static Frame decode(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < 14) {
            throw new IOException("Frame too short");
        }

        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);

        int magic = buffer.getShort() & 0xFFFF;
        if (magic != MAGIC) {
            throw new IOException("Invalid frame magic");
        }

        int protocolVersion = buffer.get() & 0xFF;
        int packetType = buffer.get() & 0xFF;
        int flags = buffer.getShort() & 0xFFFF;
        int requestId = buffer.getInt();
        int bodyLen = buffer.getInt();

        if (bodyLen < 0 || bodyLen > 16_777_216 || bodyLen != buffer.remaining()) {
            throw new IOException("Invalid frame body length");
        }

        byte[] bodyBytes = new byte[bodyLen];
        buffer.get(bodyBytes);

        return new Frame(protocolVersion, packetType, flags, requestId, decodeBody(bodyBytes));
    }

    private static byte[] encodeBody(Map<String, Object> body) throws IOException {
        try {
            try (ArrayBufferOutput output = new ArrayBufferOutput(); MessagePacker packer = MessagePack.newDefaultPacker(output)) {
                packAny(packer, body);
                packer.flush();
                return output.toByteArray();
            }
        } catch (LinkageError e) {
            throw new IOException("msgpack not available or incompatible on this client", e);
        }
    }

    private static Map<String, Object> decodeBody(byte[] bytes) throws IOException {
        try {
            try (MessageUnpacker unpacker = MessagePack.newDefaultUnpacker(bytes)) {
                Object value = unpackAny(unpacker);
                if (value instanceof Map<?, ?> map) {
                    Map<String, Object> result = new LinkedHashMap<>();
                    for (Map.Entry<?, ?> entry : map.entrySet()) {
                        result.put(String.valueOf(entry.getKey()), entry.getValue());
                    }
                    return result;
                }
                return Map.of();
            }
        } catch (LinkageError e) {
            throw new IOException("msgpack not available or incompatible on this client", e);
        }
    }

    private static void packAny(MessagePacker packer, Object value) throws IOException {
        if (value == null) {
            packer.packNil();
            return;
        }
        if (value instanceof String text) {
            packer.packString(text);
            return;
        }
        if (value instanceof Boolean bool) {
            packer.packBoolean(bool);
            return;
        }
        if (value instanceof Integer i) {
            packer.packInt(i);
            return;
        }
        if (value instanceof Long l) {
            packer.packLong(l);
            return;
        }
        if (value instanceof Float f) {
            packer.packFloat(f);
            return;
        }
        if (value instanceof Double d) {
            packer.packDouble(d);
            return;
        }
        if (value instanceof Number number) {
            packer.packDouble(number.doubleValue());
            return;
        }
        if (value instanceof byte[] binary) {
            packer.packBinaryHeader(binary.length);
            packer.writePayload(binary);
            return;
        }
        if (value instanceof List<?> list) {
            packer.packArrayHeader(list.size());
            for (Object item : list) {
                packAny(packer, item);
            }
            return;
        }
        if (value instanceof Map<?, ?> map) {
            packer.packMapHeader(map.size());
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                packAny(packer, String.valueOf(entry.getKey()));
                packAny(packer, entry.getValue());
            }
            return;
        }

        packer.packString(String.valueOf(value));
    }

    private static Object unpackAny(MessageUnpacker unpacker) throws IOException {
        MessageFormat format = unpacker.getNextFormat();
        return switch (format.getValueType()) {
            case NIL -> {
                unpacker.unpackNil();
                yield null;
            }
            case BOOLEAN -> unpacker.unpackBoolean();
            case INTEGER -> unpacker.unpackLong();
            case FLOAT -> unpacker.unpackDouble();
            case STRING -> unpacker.unpackString();
            case BINARY -> {
                int len = unpacker.unpackBinaryHeader();
                byte[] payload = new byte[len];
                unpacker.readPayload(payload);
                yield payload;
            }
            case ARRAY -> {
                int size = unpacker.unpackArrayHeader();
                List<Object> list = new ArrayList<>(size);
                for (int i = 0; i < size; i++) {
                    list.add(unpackAny(unpacker));
                }
                yield list;
            }
            case MAP -> {
                int size = unpacker.unpackMapHeader();
                Map<String, Object> map = new LinkedHashMap<>(size);
                for (int i = 0; i < size; i++) {
                    Object key = unpackAny(unpacker);
                    Object val = unpackAny(unpacker);
                    map.put(String.valueOf(key), val);
                }
                yield map;
            }
            case EXTENSION -> {
                var header = unpacker.unpackExtensionTypeHeader();
                byte[] payload = new byte[header.getLength()];
                unpacker.readPayload(payload);
                yield payload;
            }
        };
    }
}
