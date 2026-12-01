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
    private static volatile int statusProbeTimeoutMs = 500;
    private static volatile long statusPositiveTtlSeconds = 300;
    private static volatile long statusNegativeTtlSeconds = 300;
    private static volatile int tcpMaxRetries = 5;
    private static volatile int tcpConnectTimeoutMs = 3000;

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
            statusProbeTimeoutMs = readInt(compact, "probe_timeout_ms", statusProbeTimeoutMs);
            statusPositiveTtlSeconds = readInt(compact, "cache_ttl_seconds", (int) statusPositiveTtlSeconds);
            statusNegativeTtlSeconds = readInt(compact, "negative_cache_ttl_seconds", (int) statusNegativeTtlSeconds);
            tcpMaxRetries = readInt(compact, "max_retries", tcpMaxRetries);
            tcpConnectTimeoutMs = readInt(compact, "connect_timeout_ms", tcpConnectTimeoutMs);
        } catch (IOException ex) {
            PjbClientMod.LOGGER.warn("Could not load {}; developer mode disabled", FILE_NAME, ex);
        }
        PjbClientMod.LOGGER.debug("PJB client config: {} (developer_mode={}, probe_timeout_ms={}, cache_ttl={}s, negative_ttl={}s)",
                path, developerMode, statusProbeTimeoutMs, statusPositiveTtlSeconds, statusNegativeTtlSeconds);
    }

    public static boolean isDeveloperMode() {
        return developerMode;
    }

    public static Path path() {
        return path;
    }

    public static int statusProbeTimeoutMs() {
        return statusProbeTimeoutMs;
    }

    public static long statusPositiveTtlSeconds() {
        return statusPositiveTtlSeconds;
    }

    public static long statusNegativeTtlSeconds() {
        return statusNegativeTtlSeconds;
    }

    public static int tcpMaxRetries() {
        return tcpMaxRetries;
    }

    public static int tcpConnectTimeoutMs() {
        return tcpConnectTimeoutMs;
    }

    private static int readInt(String compact, String key, int fallback) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("\"" + key + "\"\\s*:\\s*(\\d+)").matcher(compact);
        return matcher.find() ? Math.max(1, Integer.parseInt(matcher.group(1))) : fallback;
    }
}
