package com.pyjavabridge.client.net;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ServerListIconTest {
    private static String pngBase64(int width, int height) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", bytes);
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    @Test
    void iconsUpTo512AreAccepted() throws IOException {
        assertNotNull(ServerListStatusRenderer.favicon(Map.of("favicon", pngBase64(128, 128))));
        assertNotNull(ServerListStatusRenderer.favicon(Map.of("favicon", pngBase64(512, 512))));
    }

    @Test
    void oversizedAndInvalidIconsAreRejected() throws IOException {
        assertNull(ServerListStatusRenderer.favicon(Map.of("favicon", pngBase64(600, 600))));
        assertNull(ServerListStatusRenderer.favicon(Map.of("favicon", Base64.getEncoder().encodeToString(new byte[] {1, 2, 3}))));
        assertNull(ServerListStatusRenderer.favicon(null));
    }
}
