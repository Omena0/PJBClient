package com.pyjavabridge.client.net;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ServerListBannerTest {
    private static String pngBase64(int width, int height) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", bytes);
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    @Test
    void bannerUpTo2048x512IsAccepted() throws IOException {
        assertNotNull(ServerListStatusRenderer.background(Map.of("motd", Map.of("background", pngBase64(2048, 512)))));
    }

    @Test
    void bannerLargerThanLimitIsRejected() throws IOException {
        assertNull(ServerListStatusRenderer.background(Map.of("motd", Map.of("background", pngBase64(2049, 512)))));
        assertNull(ServerListStatusRenderer.background(Map.of("motd", Map.of("background", pngBase64(2048, 513)))));
    }
}
