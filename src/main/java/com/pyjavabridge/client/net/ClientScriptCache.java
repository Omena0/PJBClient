package com.pyjavabridge.client.net;

import com.pyjavabridge.client.ClientDiagnostics;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Persistent per-server cache of client scripts, keyed by content hash. */
public final class ClientScriptCache {
    public record Entry(String name, String hash, String source, String metadataJson, boolean autoStart) { }

    private static final Map<String, Map<String, Entry>> entries = new LinkedHashMap<>();
    private static volatile Path file;

    private ClientScriptCache() {
    }

    public static synchronized void load() {
        file = FabricLoader.getInstance().getConfigDir().resolve("pjb_client_scripts.txt");
        entries.clear();
        if (!Files.exists(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] parts = line.split("\\|", -1);
                if (parts.length < 6) continue;
                String server = decode(parts[0]);
                String name = decode(parts[1]);
                String hash = parts[2];
                boolean auto = Boolean.parseBoolean(parts[3]);
                String source = decode(parts[4]);
                String metadata = decode(parts[5]);
                entries.computeIfAbsent(server, ignored -> new LinkedHashMap<>())
                        .put(name, new Entry(name, hash, source, metadata, auto));
            }
        } catch (IOException ex) {
            ClientDiagnostics.warn("Could not read " + file + ": " + ex.getMessage());
        }
    }

    public static synchronized Entry get(String server, String name) {
        Map<String, Entry> values = entries.get(server == null ? "" : server);
        return values == null ? null : values.get(name);
    }

    public static synchronized void put(String server, Entry entry) {
        entries.computeIfAbsent(server == null ? "" : server, ignored -> new LinkedHashMap<>())
                .put(entry.name(), entry);
        save();
    }

    public static String hash(String source) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((source == null ? "" : source).getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            return "";
        }
    }

    private static synchronized void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            List<String> lines = new ArrayList<>();
            for (Map.Entry<String, Map<String, Entry>> server : entries.entrySet()) {
                for (Entry entry : server.getValue().values()) {
                    lines.add(encode(server.getKey()) + "|" + encode(entry.name()) + "|" + entry.hash()
                            + "|" + entry.autoStart() + "|" + encode(entry.source()) + "|" + encode(entry.metadataJson()));
                }
            }
            Files.write(file, lines, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            ClientDiagnostics.warn("Could not save " + file + ": " + ex.getMessage());
        }
    }

    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String value) {
        return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
    }
}
