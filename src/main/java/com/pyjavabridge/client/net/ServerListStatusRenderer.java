package com.pyjavabridge.client.net;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Converts a proto-v2 status body into display strings. Kept independent of
 * Minecraft classes so it is unit-testable.
 */
public final class ServerListStatusRenderer {
    private ServerListStatusRenderer() {
    }

    public static List<String> motdLines(Map<String, Object> body) {
        List<String> lines = new ArrayList<>();
        Object rich = body == null ? null : body.get("motd_lines");
        if (rich instanceof List<?> list) {
            for (Object line : list) {
                String text = stripComponent(line);
                if (!text.isBlank()) lines.add(text);
                if (lines.size() == 4) break;
            }
        }
        if (lines.isEmpty()) {
            Object motd = body == null ? null : body.get("motd");
            if (motd != null) {
                for (String line : stripComponent(motd).split("\\n", -1)) {
                    if (!line.isBlank()) lines.add(line);
                    if (lines.size() == 4) break;
                }
            }
        }
        return lines;
    }

    public static String onlineText(Map<String, Object> body) {
        if (body == null) return "0/0";
        Object online = body.get("online_players");
        Object max = body.get("max_players");
        return (online == null ? "?" : String.valueOf(online)) + "/" + (max == null ? "?" : String.valueOf(max));
    }

    public static byte[] favicon(Map<String, Object> body) {
        if (body == null) return null;
        Object value = body.get("favicon");
        if (!(value instanceof String text) || text.isBlank()) return null;
        String base64 = text.startsWith("data:image/png;base64,") ? text.substring("data:image/png;base64,".length()) : text;
        try {
            byte[] png = java.util.Base64.getDecoder().decode(base64);
            return isValidPng(png) && png.length <= 2_000_000 ? png : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    static boolean isValidPng(byte[] bytes) {
        if (bytes == null || bytes.length < 24) return false;
        int[] signature = {0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        for (int i = 0; i < signature.length; i++) {
            if ((bytes[i] & 0xFF) != signature[i]) return false;
        }
        int width = ((bytes[16] & 0xFF) << 24) | ((bytes[17] & 0xFF) << 16) | ((bytes[18] & 0xFF) << 8) | (bytes[19] & 0xFF);
        int height = ((bytes[20] & 0xFF) << 24) | ((bytes[21] & 0xFF) << 16) | ((bytes[22] & 0xFF) << 8) | (bytes[23] & 0xFF);
        return width > 0 && height > 0 && width <= 256 && height <= 256;
    }

    private static String stripComponent(Object value) {
        if (value == null) return "";
        if (value instanceof String text) return text;
        if (value instanceof Map<?, ?> map) {
            Object extra = map.get("extra");
            Object inner = map.get("text");
            StringBuilder out = new StringBuilder(inner == null ? "" : String.valueOf(inner));
            if (extra instanceof List<?> list) {
                for (Object child : list) out.append(stripComponent(child));
            }
            return out.toString();
        }
        return String.valueOf(value);
    }
}
