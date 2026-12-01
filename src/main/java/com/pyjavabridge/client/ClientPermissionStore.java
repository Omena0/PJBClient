package com.pyjavabridge.client;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Per-server remembered capability grants. */
public final class ClientPermissionStore {
    private static final Map<String, Set<String>> grants = new ConcurrentHashMap<>();
    private static volatile Path file;

    private ClientPermissionStore() {
    }

    public static synchronized void load() {
        file = FabricLoader.getInstance().getConfigDir().resolve("pjb_client_permissions.json");
        grants.clear();
        if (!Files.exists(file)) return;
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            java.util.regex.Matcher server = java.util.regex.Pattern
                    .compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*\\[([^]]*)]").matcher(text);
            while (server.find()) {
                Set<String> values = new LinkedHashSet<>();
                java.util.regex.Matcher value = java.util.regex.Pattern
                        .compile("\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(server.group(2));
                while (value.find()) values.add(unescape(value.group(1)));
                grants.put(unescape(server.group(1)), values);
            }
        } catch (IOException ex) {
            ClientDiagnostics.warn("Could not read " + file + ": " + ex.getMessage());
        }
    }

    public static Set<String> get(String serverKey) {
        Set<String> values = grants.get(serverKey == null ? "" : serverKey);
        return values == null ? Set.of() : Set.copyOf(values);
    }

    public static synchronized void remember(String serverKey, List<String> capabilities) {
        if (serverKey == null || capabilities == null || capabilities.isEmpty()) return;
        grants.computeIfAbsent(serverKey, ignored -> new LinkedHashSet<>()).addAll(capabilities);
        save();
    }

    public static synchronized void forget(String serverKey, List<String> capabilities) {
        Set<String> values = grants.get(serverKey);
        if (values == null) return;
        values.removeAll(capabilities);
        if (values.isEmpty()) grants.remove(serverKey);
        save();
    }

    private static synchronized void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            StringBuilder text = new StringBuilder("{\n");
            boolean first = true;
            for (Map.Entry<String, Set<String>> entry : grants.entrySet()) {
                if (!first) text.append(",\n");
                first = false;
                text.append("  \"").append(escape(entry.getKey())).append("\": [");
                boolean firstValue = true;
                for (String value : entry.getValue()) {
                    if (!firstValue) text.append(", ");
                    firstValue = false;
                    text.append('"').append(escape(value)).append('"');
                }
                text.append(']');
            }
            text.append("\n}\n");
            Files.writeString(file, text.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            ClientDiagnostics.warn("Could not save " + file + ": " + ex.getMessage());
        }
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String unescape(String value) {
        return value.replace("\\\"", "\"").replace("\\\\", "\\");
    }
}
