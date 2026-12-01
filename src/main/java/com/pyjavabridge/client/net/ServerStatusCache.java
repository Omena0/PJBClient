package com.pyjavabridge.client.net;

import com.pyjavabridge.client.ClientDiagnostics;
import com.pyjavabridge.client.DeveloperConfig;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-address proto-v2 availability cache. Persisted so a CLOSED server is not
 * probed again until its negative TTL expires.
 */
public final class ServerStatusCache {
    public enum State { UNKNOWN, SUPPORTED, CLOSED, INCOMPATIBLE }

    public record Entry(State state, long checkedAtMs, long ttlSeconds, long port, int protocol, String reason) {
    }

    private static final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private static volatile Path file;

    private ServerStatusCache() {
    }

    public static synchronized void load() {
        file = FabricLoader.getInstance().getConfigDir().resolve("pjb_client_servers.json");
        entries.clear();
        if (!Files.exists(file)) return;
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            for (Map.Entry<String, Object> entry : parseFlat(text).entrySet()) {
                String[] parts = String.valueOf(entry.getValue()).split("\\|", -1);
                if (parts.length < 5) continue;
                try {
                    entries.put(entry.getKey(), new Entry(
                            State.valueOf(parts[0]), Long.parseLong(parts[1]), Long.parseLong(parts[2]),
                            Long.parseLong(parts[3]), Integer.parseInt(parts[4]), parts.length > 5 ? parts[5] : ""));
                } catch (RuntimeException ignored) {
                }
            }
        } catch (IOException ex) {
            ClientDiagnostics.warn("Could not read " + file + ": " + ex.getMessage());
        }
    }

    public static String key(String host, int port) {
        String normalized = host == null ? "" : host.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("[")) normalized = normalized.substring(1, normalized.indexOf(']') > 0 ? normalized.indexOf(']') : normalized.length());
        return normalized + ":" + port;
    }

    public static Entry get(String key) {
        Entry entry = entries.get(key);
        if (entry == null) return null;
        long ageSeconds = (System.currentTimeMillis() - entry.checkedAtMs()) / 1000L;
        long ttl = entry.state() == State.SUPPORTED
                ? DeveloperConfig.statusPositiveTtlSeconds()
                : DeveloperConfig.statusNegativeTtlSeconds();
        return ageSeconds >= ttl ? null : entry;
    }

    public static void put(String key, Entry entry) {
        entries.put(key, entry);
        save();
    }

    public static void invalidate(String key) {
        entries.remove(key);
        save();
    }

    public static Map<String, Entry> all() {
        return new LinkedHashMap<>(entries);
    }

    private static synchronized void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            StringBuilder text = new StringBuilder("{\n");
            boolean first = true;
            for (Map.Entry<String, Entry> entry : entries.entrySet()) {
                if (!first) text.append(",\n");
                first = false;
                Entry value = entry.getValue();
                String encoded = value.state() + "|" + value.checkedAtMs() + "|" + value.ttlSeconds() + "|"
                        + value.port() + "|" + value.protocol() + "|" + value.reason().replace("|", "/");
                text.append("  ").append(jsonString(entry.getKey())).append(": ").append(jsonString(encoded));
            }
            text.append("\n}\n");
            Files.writeString(file, text.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            ClientDiagnostics.warn("Could not save " + file + ": " + ex.getMessage());
        }
    }

    private static Map<String, Object> parseFlat(String text) {
        Map<String, Object> out = new LinkedHashMap<>();
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(text);
        while (matcher.find()) {
            out.put(unescape(matcher.group(1)), unescape(matcher.group(2)));
        }
        return out;
    }

    private static String jsonString(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String unescape(String value) {
        return value.replace("\\\"", "\"").replace("\\\\", "\\");
    }
}
