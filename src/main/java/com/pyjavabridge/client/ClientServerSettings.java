package com.pyjavabridge.client;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

/** Per-server client-mod enable/disable state. */
public final class ClientServerSettings {
    private static final Set<String> disabled = new LinkedHashSet<>();
    private static volatile Path file;

    private ClientServerSettings() {
    }

    public static synchronized void load() {
        file = FabricLoader.getInstance().getConfigDir().resolve("pjb_client_disabled_servers.txt");
        disabled.clear();
        if (!Files.exists(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (!line.isBlank()) disabled.add(line);
            }
        } catch (IOException ex) {
            ClientDiagnostics.warn("Could not read " + file + ": " + ex.getMessage());
        }
    }

    public static synchronized boolean isDisabled(String serverKey) {
        return serverKey != null && disabled.contains(serverKey);
    }

    public static synchronized void setDisabled(String serverKey, boolean value) {
        if (serverKey == null) return;
        if (value) disabled.add(serverKey); else disabled.remove(serverKey);
        save();
    }

    private static synchronized void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, disabled, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            ClientDiagnostics.warn("Could not save " + file + ": " + ex.getMessage());
        }
    }
}
