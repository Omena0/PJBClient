package com.pyjavabridge.client.capabilities;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ArgTypeDecoder {
    private ArgTypeDecoder() {
    }

    public static Object decode(Object value, HandleStore handles) {
        if (value instanceof Map<?, ?> map) {
            if (map.size() == 1) {
                Map.Entry<?, ?> entry = map.entrySet().iterator().next();
                String key = String.valueOf(entry.getKey());
                if (key.startsWith("$")) {
                    return decodeTyped(key, entry.getValue(), handles);
                }
            }

            Map<String, Object> decoded = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                decoded.put(String.valueOf(entry.getKey()), decode(entry.getValue(), handles));
            }
            return decoded;
        }

        if (value instanceof List<?> list) {
            List<Object> decoded = new ArrayList<>(list.size());
            for (Object item : list) {
                decoded.add(decode(item, handles));
            }
            return decoded;
        }

        return value;
    }

    private static Object decodeTyped(String type, Object raw, HandleStore handles) {
        return switch (type) {
            case "$vec3" -> decodeVec3(raw);
            case "$img.png", "$img.jpg" -> decodeBase64Bytes(raw);
            case "$img.raw" -> decodeRawImage(raw);
            case "$ui.element" -> raw == null ? null : handles.get(String.valueOf(raw));
            default -> raw;
        };
    }

    private static Object decodeVec3(Object raw) {
        if (!(raw instanceof List<?> list) || list.size() < 3) {
            return Map.of("x", 0.0, "y", 0.0, "z", 0.0);
        }

        double x = asDouble(list.get(0));
        double y = asDouble(list.get(1));
        double z = asDouble(list.get(2));

        return Map.of("x", x, "y", y, "z", z);
    }

    private static byte[] decodeBase64Bytes(Object raw) {
        if (!(raw instanceof String text)) {
            return new byte[0];
        }
        return Base64.getDecoder().decode(text);
    }

    private static Map<String, Object> decodeRawImage(Object raw) {
        byte[] bytes = decodeBase64Bytes(raw);
        if (bytes.length < 4) {
            throw new IllegalArgumentException("$img.raw payload must contain at least 4 bytes");
        }

        ByteBuffer header = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.BIG_ENDIAN);
        int width = header.getShort() & 0xFFFF;
        int height = header.getShort() & 0xFFFF;
        int expected = 4 + (width * height * 4);
        if (bytes.length != expected) {
            throw new IllegalArgumentException("$img.raw size mismatch: expected " + expected + " got " + bytes.length);
        }

        byte[] rgba = new byte[bytes.length - 4];
        System.arraycopy(bytes, 4, rgba, 0, rgba.length);

        return Map.of(
                "width", width,
                "height", height,
                "rgba", rgba
        );
    }

    private static double asDouble(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }

        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (Exception ignored) {
            return 0.0;
        }
    }
}
