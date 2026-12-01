package com.pyjavabridge.client.net;

import com.pyjavabridge.client.ClientDiagnostics;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/** Persistent per-server client resources fetched via the proto-v2 manifest. */
public final class ClientResourceCache {
    public record Entry(String name, String hash, String contentType, String dataBase64) { }

    private static final Map<String, Map<String, Entry>> entries = new LinkedHashMap<>();
    private static volatile Path file;

    private ClientResourceCache() {
    }

    public static synchronized void load() {
        file = FabricLoader.getInstance().getConfigDir().resolve("pjb_client_resources.txt");
        entries.clear();
        if (!Files.exists(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] p = line.split("\\|", -1);
                if (p.length < 5) continue;
                String server = dec(p[0]);
                String name = dec(p[1]);
                entries.computeIfAbsent(server, ignored -> new LinkedHashMap<>())
                        .put(name, new Entry(name, p[2], dec(p[3]), p[4]));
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

    private static synchronized void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            StringBuilder out = new StringBuilder();
            for (Map.Entry<String, Map<String, Entry>> server : entries.entrySet()) {
                for (Entry entry : server.getValue().values()) {
                    out.append(enc(server.getKey())).append('|').append(enc(entry.name())).append('|')
                            .append(entry.hash()).append('|').append(enc(entry.contentType())).append('|')
                            .append(entry.dataBase64()).append('\n');
                }
            }
            Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            ClientDiagnostics.warn("Could not save " + file + ": " + ex.getMessage());
        }
    }

    private static String enc(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
    }

    private static String dec(String value) {
        return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
    }
}
