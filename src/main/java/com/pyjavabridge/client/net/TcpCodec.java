package com.pyjavabridge.client.net;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;

/** proto-v2 TCP framing: 14-byte header + MessagePack body. */
public final class TcpCodec {
    public static final int MAGIC = 0x504A;
    public static final int TCP_PROTOCOL_VERSION = 2;
    public static final int HEADER_BYTES = 14;
    public static final int MAX_BODY_BYTES = 16_777_216;

    private TcpCodec() {
    }

    public record Decoded(int version, int packetType, int flags, int requestId, Map<String, Object> body) {
    }

    public static byte[] encode(int packetType, int flags, int requestId, Map<String, Object> body) throws IOException {
        byte[] encoded = encodeBody(body == null ? Map.of() : body);
        ByteBuffer buffer = ByteBuffer.allocate(HEADER_BYTES + encoded.length).order(ByteOrder.BIG_ENDIAN);
        buffer.putShort((short) MAGIC);
        buffer.put((byte) TCP_PROTOCOL_VERSION);
        buffer.put((byte) packetType);
        buffer.putShort((short) flags);
        buffer.putInt(requestId);
        buffer.putInt(encoded.length);
        buffer.put(encoded);
        return buffer.array();
    }

    public static Decoded decode(byte[] frame) throws IOException {
        if (frame == null || frame.length < HEADER_BYTES) {
            throw new IOException("Frame too short");
        }
        ByteBuffer buffer = ByteBuffer.wrap(frame).order(ByteOrder.BIG_ENDIAN);
        if ((buffer.getShort() & 0xFFFF) != MAGIC) {
            throw new IOException("Invalid frame magic");
        }
        int version = buffer.get() & 0xFF;
        if (version != TCP_PROTOCOL_VERSION) {
            throw new IOException("Unsupported TCP protocol version: " + version);
        }
        int packetType = buffer.get() & 0xFF;
        int flags = buffer.getShort() & 0xFFFF;
        int requestId = buffer.getInt();
        int bodyLength = buffer.getInt();
        if (bodyLength < 0 || bodyLength > MAX_BODY_BYTES || buffer.remaining() != bodyLength) {
            throw new IOException("Invalid frame body length");
        }
        byte[] body = new byte[bodyLength];
        buffer.get(body);
        return new Decoded(version, packetType, flags, requestId, decodeBody(body));
    }

    public static byte[] readFrame(InputStream in) throws IOException {
        byte[] header = in.readNBytes(HEADER_BYTES);
        if (header.length == 0) return null;
        if (header.length != HEADER_BYTES) throw new EOFException("Truncated frame header");
        int bodyLength = ByteBuffer.wrap(header, 10, 4).order(ByteOrder.BIG_ENDIAN).getInt();
        if (bodyLength < 0 || bodyLength > MAX_BODY_BYTES) throw new IOException("Invalid frame body length");
        byte[] body = in.readNBytes(bodyLength);
        if (body.length != bodyLength) throw new EOFException("Truncated frame body");
        byte[] frame = new byte[HEADER_BYTES + bodyLength];
        System.arraycopy(header, 0, frame, 0, HEADER_BYTES);
        System.arraycopy(body, 0, frame, HEADER_BYTES, bodyLength);
        return frame;
    }

    public static void writeFrame(OutputStream out, byte[] frame) throws IOException {
        if (frame == null || frame.length == 0) return;
        synchronized (out) {
            out.write(frame);
            out.flush();
        }
    }

    private static byte[] encodeBody(Map<String, Object> body) throws IOException {
        // Reuse the v1 MessagePack body codec: the logical bodies are unchanged.
        byte[] logical = FrameCodec.encode(PacketTypes.HEARTBEAT, 0, 0, body);
        return java.util.Arrays.copyOfRange(logical, HEADER_BYTES, logical.length);
    }

    private static Map<String, Object> decodeBody(byte[] body) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(HEADER_BYTES + body.length).order(ByteOrder.BIG_ENDIAN);
        buffer.putShort((short) MAGIC);
        buffer.put((byte) FrameCodec.PROTOCOL_VERSION);
        buffer.put((byte) PacketTypes.HEARTBEAT);
        buffer.putShort((short) 0);
        buffer.putInt(0);
        buffer.putInt(body.length);
        buffer.put(body);
        return FrameCodec.decode(buffer.array()).body();
    }
}
