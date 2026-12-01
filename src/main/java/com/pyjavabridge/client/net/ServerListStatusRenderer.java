package com.pyjavabridge.client.net;

import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;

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

    public static Text motdText(Map<String, Object> body) {
        List<String> plain = motdLines(body);
        MutableText out = Text.literal("");
        Object rich = body == null ? null : body.get("motd");
        if (rich instanceof Map<?, ?> motdMap) rich = motdMap.get("lines");
        if (rich instanceof List<?> list) {
            MutableText combined = Text.literal("");
            int lines = 0;
            for (Object line : list) {
                if (lines > 0) combined = combined.append(Text.literal("\n"));
                combined = combined.append(parseLine(line));
                lines++;
                if (lines == 4) break;
            }
            if (lines == 1) return parseLine(list.get(0));
            if (lines > 0) return combined;
        }
        if (plain.isEmpty()) return Text.literal("");
        for (int i = 0; i < plain.size(); i++) {
            if (i > 0) out = out.append(Text.literal("\n"));
            out = out.append(Text.literal(plain.get(i)));
        }
        return out;
    }

    private static MutableText parseLine(Object line) {
        if (line instanceof String text) return Text.literal(text);
        if (!(line instanceof Map<?, ?> map)) return Text.literal(String.valueOf(line == null ? "" : line));
        Object runsValue = map.get("runs");
        if (runsValue instanceof List<?> runs && !runs.isEmpty()) {
            MutableText out = Text.literal("");
            for (Object run : runs) {
                if (!(run instanceof Map<?, ?> runMap)) continue;
                String text = String.valueOf(runMap.get("text") == null ? "" : runMap.get("text"));
                out = out.append(parseCharacters(text, runMap, map));
            }
            return out;
        }
        String text = String.valueOf(map.get("text") == null ? "" : map.get("text"));
        return parseCharacters(text, map, map);
    }

    private static MutableText parseCharacters(String text, Map<?, ?> styleSource, Map<?, ?> lineSource) {
        MutableText result = Text.literal("");
        int length = text.length();
        for (int i = 0; i < length; i++) {
            Style style = styleFor(styleSource, lineSource, length <= 1 ? 0.0 : (double) i / (length - 1));
            result = result.append(Text.literal(String.valueOf(text.charAt(i))).setStyle(style));
        }
        return result;
    }

    private static Style styleFor(Map<?, ?> run, Map<?, ?> line, double position) {
        Map<?, ?> source = run;
        Style style = Style.EMPTY;
        Object color = source.get("color");
        if (color == null) color = line.get("color");
        Integer rgb = rgb(color);
        if (rgb != null) style = style.withColor(TextColor.fromRgb(rgb));
        Map<?, ?> format = source.get("format") instanceof Map<?, ?> f ? f : null;
        if (format != null) {
            style = style.withBold(bool(format.get("bold")));
            style = style.withItalic(bool(format.get("italic")));
            style = style.withUnderline(bool(format.get("underlined")));
            style = style.withStrikethrough(bool(format.get("strikethrough")));
            style = style.withObfuscated(bool(format.get("obfuscated")));
        }
        Object gradientValue = source.get("gradient");
        if (gradientValue == null) gradientValue = line.get("gradient");
        if (gradientValue instanceof Map<?, ?> gradient) {
            Integer start = rgb(gradient.get("from"));
            Integer end = rgb(gradient.get("to"));
            if (start != null && end != null) {
                double angle = number(gradient.get("angle"), 0.0);
                double t = position;
                if (Math.abs(Math.cos(Math.toRadians(angle))) < 0.01) t = 0.0;
                else if (Math.cos(Math.toRadians(angle)) < 0) t = 1.0 - t;
                style = style.withColor(TextColor.fromRgb(lerpRgb(start, end, t)));
            }
        }
        return style;
    }

    private static boolean bool(Object value) {
        return value instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(value));
    }

    private static double number(Object value, double fallback) {
        return value instanceof Number n ? n.doubleValue() : fallback;
    }

    private static Integer rgb(Object value) {
        if (value instanceof Number n) return n.intValue() & 0xFFFFFF;
        if (!(value instanceof String text) || text.isBlank()) return null;
        String color = text.trim();
        if (color.startsWith("#")) color = color.substring(1);
        if (color.length() == 8) color = color.substring(2);
        try {
            return Integer.parseInt(color, 16) & 0xFFFFFF;
        } catch (NumberFormatException ignored) {
            return switch (text.toLowerCase()) {
                case "black" -> 0x000000; case "dark_blue" -> 0x0000AA; case "dark_green" -> 0x00AA00;
                case "dark_aqua" -> 0x00AAAA; case "dark_red" -> 0xAA0000; case "dark_purple" -> 0xAA00AA;
                case "gold" -> 0xFFAA00; case "gray", "grey" -> 0xAAAAAA; case "dark_gray", "dark_grey" -> 0x555555;
                case "blue" -> 0x5555FF; case "green" -> 0x55FF55; case "aqua" -> 0x55FFFF;
                case "red" -> 0xFF5555; case "light_purple" -> 0xFF55FF; case "yellow" -> 0xFFFF55;
                case "white" -> 0xFFFFFF; default -> null;
            };
        }
    }

    private static int lerpRgb(int from, int to, double t) {
        int r = (int) Math.round(((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
        int g = (int) Math.round(((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
        int b = (int) Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
        return (r << 16) | (g << 8) | b;
    }

    public static List<String> motdLines(Map<String, Object> body) {
        List<String> lines = new ArrayList<>();
        Object rich = body == null ? null : body.get("motd");
        if (rich instanceof Map<?, ?> motdMap) rich = motdMap.get("lines");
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

    public static byte[] background(Map<String, Object> body) {
        if (body == null) return null;
        Object motd = body.get("motd");
        Object value = motd instanceof Map<?, ?> map ? map.get("background") : body.get("background");
        if (!(value instanceof String text) || text.isBlank()) return null;
        String base64 = text.startsWith("data:image/png;base64,") ? text.substring("data:image/png;base64,".length()) : text;
        try {
            byte[] png = java.util.Base64.getDecoder().decode(base64);
            return isValidPng(png) && png.length <= 4_000_000 ? png : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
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
        return width > 0 && height > 0 && width <= 512 && height <= 512;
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
