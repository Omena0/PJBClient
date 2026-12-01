package com.pyjavabridge.client.net;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerListStatusRendererTest {
    @Test
    void rendersRichLinesAndFallsBackToFoldedMotd() {
        assertEquals(List.of("Line A", "Line B2"), ServerListStatusRenderer.motdLines(Map.of(
                "motd", "ignored",
                "motd_lines", List.of(Map.of("text", "Line A"), Map.of("text", "Line B", "extra", List.of(Map.of("text", "2")))))));
        assertEquals(List.of("one", "two"), ServerListStatusRenderer.motdLines(Map.of("motd", "one\ntwo")));
        assertEquals(List.of(), ServerListStatusRenderer.motdLines(null));
    }

    @Test
    void formatsPlayerCount() {
        assertEquals("3/20", ServerListStatusRenderer.onlineText(Map.of("online_players", 3, "max_players", 20)));
        assertEquals("0/0", ServerListStatusRenderer.onlineText(null));
    }

    @Test
    void acceptsOnlyPngIconsWithin256Pixels() throws Exception {
        byte[] valid = png(128, 128);
        assertArrayEquals(valid, ServerListStatusRenderer.favicon(Map.of(
                "favicon", java.util.Base64.getEncoder().encodeToString(valid))));
        assertNull(ServerListStatusRenderer.favicon(Map.of("favicon", java.util.Base64.getEncoder().encodeToString(png(300, 300)))));
        assertNull(ServerListStatusRenderer.favicon(Map.of("favicon", "not-base64!!")));
        assertTrue(ServerListStatusRenderer.isValidPng(valid));
    }

    private static byte[] png(int width, int height) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
        out.write(ByteBuffer.allocate(8).putInt(13).put("IHDR".getBytes()).array());
        out.write(ByteBuffer.allocate(8).putInt(width).putInt(height).array());
        out.write(new byte[]{8, 6, 0, 0, 0, 0, 0, 0, 0});
        return out.toByteArray();
    }
}
