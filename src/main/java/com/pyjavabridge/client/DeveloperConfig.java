package com.pyjavabridge.client;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Client-owned debug settings loaded from config/pjb_client.json. */
public final class DeveloperConfig {
    private static final String FILE_NAME = "pjb_client.json";
    private static volatile boolean developerMode = false;
    private static volatile Path path;

    private DeveloperConfig() {
    }

    public static synchronized void load() {
        path = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
        developerMode = false;
        try {
            Files.createDirectories(path.getParent());
            if (!Files.exists(path)) {
                Files.writeString(path, "{\n  \"developer_mode\": false\n}\n", StandardCharsets.UTF_8);
                return;
            }
            String text = Files.readString(path, StandardCharsets.UTF_8);
            // Deliberately small parser: this is a single boolean switch and
            // must not pull Minecraft/gson classes into early client init.
            String compact = text.replace(" ", "").replace("\n", "").replace("\r", "").replace("\t", "");
            if (compact.contains("\"developer_mode\":true") || compact.contains("\"developerMode\":true")) {
                developerMode = true;
            }
        } catch (IOException ex) {
            PjbClientMod.LOGGER.warn("Could not load {}; developer mode disabled", FILE_NAME, ex);
        }
        PjbClientMod.LOGGER.info("PJB client config: {} (developer_mode={})", path, developerMode);
    }

    public static boolean isDeveloperMode() {
        return developerMode;
    }

    public static Path path() {
        return path;
    }
}
