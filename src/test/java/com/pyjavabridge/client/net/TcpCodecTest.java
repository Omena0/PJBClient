package com.pyjavabridge.client.net;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TcpCodecTest {
    @Test
    void roundTripsLogicalBody() throws IOException {
        Map<String, Object> body = Map.of("status", "ok", "protocol", 2, "items", List.of("a", 3, true));
        byte[] frame = TcpCodec.encode(PacketTypes.STATUS_RESPONSE, 5, 12, body);
        TcpCodec.Decoded decoded = TcpCodec.decode(frame);
        assertEquals(PacketTypes.STATUS_RESPONSE, decoded.packetType());
        assertEquals(5, decoded.flags());
        assertEquals(12, decoded.requestId());
        assertEquals("ok", decoded.body().get("status"));
        assertEquals(2, ((Number) decoded.body().get("protocol")).intValue());
    }

    @Test
    void streamFramesAndRejectsMalformedFrames() throws IOException {
        byte[] first = TcpCodec.encode(PacketTypes.SESSION_HELLO, 0, 1, Map.of("name", "a"));
        byte[] second = TcpCodec.encode(PacketTypes.HEARTBEAT, 0, 2, Map.of());
        ByteArrayOutputStream joined = new ByteArrayOutputStream();
        joined.write(first);
        joined.write(second);
        ByteArrayInputStream in = new ByteArrayInputStream(joined.toByteArray());
        assertArrayEquals(first, TcpCodec.readFrame(in));
        assertArrayEquals(second, TcpCodec.readFrame(in));
        assertNull(TcpCodec.readFrame(in));

        byte[] badMagic = first.clone();
        badMagic[0] = 0;
        assertThrows(IOException.class, () -> TcpCodec.decode(badMagic));
        byte[] badVersion = first.clone();
        badVersion[2] = 1;
        assertThrows(IOException.class, () -> TcpCodec.decode(badVersion));
        byte[] badLength = first.clone();
        badLength[10] = 0x7F;
        assertThrows(IOException.class, () -> TcpCodec.decode(badLength));
    }

    @Test
    void parsesServerAddressesIncludingIpv6() {
        assertEquals("example.org", ClientTcpTransport.hostOf("example.org:25565"));
        assertEquals(25570, ClientTcpTransport.portOf("example.org:25570"));
        assertEquals("localhost", ClientTcpTransport.hostOf("localhost"));
        assertEquals(25565, ClientTcpTransport.portOf("localhost"));
        assertEquals("::1", ClientTcpTransport.hostOf("[::1]:25565"));
        assertEquals(25565, ClientTcpTransport.portOf("[::1]:25565"));
    }

    @Test
    void cacheKeysAreNormalizedAndRespectTtl() {
        assertEquals("example.org:25565", ServerStatusCache.key("Example.ORG", 25565));
        String key = "ttl-test-" + System.nanoTime();
        ServerStatusCache.put(key, new ServerStatusCache.Entry(
                ServerStatusCache.State.CLOSED, System.currentTimeMillis(), 300, 25566, -1, "refused"));
        assertEquals(ServerStatusCache.State.CLOSED, ServerStatusCache.get(key).state());
        ServerStatusCache.put(key, new ServerStatusCache.Entry(
                ServerStatusCache.State.CLOSED, System.currentTimeMillis() - 5_000L, 1, 25566, -1, "expired"));
        assertNull(ServerStatusCache.get(key));
        ServerStatusCache.invalidate(key);
    }
}
