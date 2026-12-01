package com.pyjavabridge.client.integration;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Manages a Fabric development client process for integration testing.
 * Uses Fabric Loom's {@code runClient} task which sets up the complete
 * Minecraft + Fabric classpath (ASM, LWJGL, etc.) automatically.
 * <p>
 * Connection detection reads the Minecraft {@code logs/latest.log} file
 * because Log4j2 writes client startup and channel messages there rather
 * than to stdout.
 */
public class FabricClientManager implements AutoCloseable {
    private static final String CONNECTED_MARKER = "PyJavaBridge Client Mod initializing";
    private static final String HELLO_ACK_MARKER = "Sending client_mod C2S";

    private final File clientModDir;
    private final File modJar;
    private final File fabricLoaderJar;
    private final int serverPort;
    private final File logsDir;
    private static volatile String virtualDisplay;

    private final boolean headless;

    /** Set by the orchestrator to the private Xvfb display the client must render on. */
    public static void setVirtualDisplay(String display) {
        virtualDisplay = display;
    }
    private Process process;
    private final StringBuilder stdoutLog = new StringBuilder();
    private final StringBuilder stderrLog = new StringBuilder();
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private Thread stdoutReader;
    private Thread stderrReader;
    private Thread logPoller;

    public FabricClientManager(File clientModDir, File modJar, File fabricLoaderJar,
                               int serverPort, File logsDir, boolean headless) {
        this.clientModDir = clientModDir;
        this.modJar = modJar;
        this.fabricLoaderJar = fabricLoaderJar;
        this.serverPort = serverPort;
        this.logsDir = logsDir;
        this.headless = headless;
    }

    public void prepare() throws IOException {
        Path runModsDir = clientModDir.toPath().resolve("run").resolve("mods");
        Files.createDirectories(runModsDir);

        Path modDest = runModsDir.resolve(modJar.getName());
        Files.copy(modJar.toPath(), modDest, StandardCopyOption.REPLACE_EXISTING);

        Path configDir = clientModDir.toPath().resolve("run").resolve("config");
        Files.createDirectories(configDir);

        // Deterministic, low-cost client settings for automated runs (isolated
        // from any personal Minecraft instance). Kept to well-known option keys.
        Path optionsFile = clientModDir.toPath().resolve("run").resolve("options.txt");
        String options = String.join("\n",
                "narrator:0",
                "maxFps:10",
                "renderDistance:4",
                "simulationDistance:5",
                "graphicsMode:0",
                "ao:false",
                "renderClouds:false",
                "particles:2",
                "entityShadows:false",
                "soundCategory_master:0.0",
                "guiScale:1",
                "fullscreen:false",
                "pauseOnLostFocus:false",
                "");
        try { Files.writeString(optionsFile, options); } catch (IOException ignored) {}

        // Remove stale latest.log so we don't detect old connection markers
        Path logsDir = clientModDir.toPath().resolve("run").resolve("logs");
        if (Files.isDirectory(logsDir)) {
            Files.list(logsDir)
                    .filter(p -> p.getFileName().toString().equals("latest.log")
                            || p.getFileName().toString().equals("debug.log"))
                    .forEach(p -> { try { Files.delete(p); } catch (IOException ignored) {} });
        }
    }

    public void start() throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add("./gradlew");
        cmd.add(":runClient");
        cmd.add("--console=plain");

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(clientModDir);
        pb.redirectErrorStream(false);

        pb.environment().put("PJB_TEST_MODE", "1");
        pb.environment().put("PJB_SERVER_LIST_TEST", "127.0.0.1:" + serverPort);
        if (headless) {
            String display = virtualDisplay;
            if (display == null) {
                throw new IllegalStateException("headless client requires a virtual display; start Xvfb first");
            }
            pb.environment().put("DISPLAY", display);
            pb.environment().put("LIBGL_ALWAYS_SOFTWARE", "1");
        }

        process = pb.start();

        stdoutReader = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    synchronized (stdoutLog) {
                        stdoutLog.append(line).append("\n");
                    }
                }
            } catch (IOException ignored) {
            }
        }, "client-stdout-reader");
        stdoutReader.setDaemon(true);
        stdoutReader.start();

        stderrReader = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    synchronized (stderrLog) {
                        stderrLog.append(line).append("\n");
                    }
                }
            } catch (IOException ignored) {
            }
        }, "client-stderr-reader");
        stderrReader.setDaemon(true);
        stderrReader.start();

        // Poll latest.log for connection markers
        logPoller = new Thread(() -> {
            Path latestLog = clientModDir.toPath().resolve("run").resolve("logs").resolve("latest.log");
            try {
                while (process != null && process.isAlive() && !connected.get()) {
                    if (Files.exists(latestLog)) {
                        String content = Files.readString(latestLog, StandardCharsets.UTF_8);
                        if (content.contains(CONNECTED_MARKER) || content.contains(HELLO_ACK_MARKER)) {
                            connected.set(true);
                            break;
                        }
                    }
                    Thread.sleep(500);
                }
            } catch (IOException | InterruptedException ignored) {
            }
        }, "client-log-poller");
        logPoller.setDaemon(true);
        logPoller.start();
    }

    public boolean waitForConnected(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (connected.get()) {
                return true;
            }
            if (process != null && !process.isAlive()) {
                return false;
            }
            Thread.sleep(500);
        }
        return connected.get();
    }

    /**
     * Waits until the client has actually sent a HELLO_ACK over the
     * {@code pyjavabridge:client_mod} channel (proving the plugin-channel
     * handshake completed, not just that the mod initialized).
     */
    public boolean waitForReady(long timeoutMs) throws InterruptedException {
        Path latestLog = clientModDir.toPath().resolve("run").resolve("logs").resolve("latest.log");
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (process != null && !process.isAlive()) {
                return false;
            }
            try {
                if (Files.exists(latestLog)) {
                    String content = Files.readString(latestLog, StandardCharsets.UTF_8);
                    if (content.contains(HELLO_ACK_MARKER)) {
                        return true;
                    }
                }
            } catch (IOException ignored) {
            }
            Thread.sleep(300);
        }
        return false;
    }

    public boolean isRunning() {
        return process != null && process.isAlive();
    }

    public String getStdoutLog() {
        synchronized (stdoutLog) {
            return stdoutLog.toString();
        }
    }

    public String getStderrLog() {
        synchronized (stderrLog) {
            return stderrLog.toString();
        }
    }

    public Process getProcess() {
        return process;
    }

    public File getLogsDir() {
        return logsDir;
    }

    public Path getLatestLogPath() {
        return clientModDir.toPath().resolve("run").resolve("logs").resolve("latest.log");
    }

    public java.nio.file.Path getLatestLog() {
        return clientModDir.toPath().resolve("run").resolve("logs").resolve("latest.log");
    }

    @Override
    public void close() {
        if (process != null && process.isAlive()) {
            process.destroy();
            try {
                if (!process.waitFor(10, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException e) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
            }
        }
        try {
            if (stdoutReader != null) stdoutReader.join(2000);
            if (stderrReader != null) stderrReader.join(2000);
            if (logPoller != null) logPoller.join(2000);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        // Persist client logs for CI artifacts / failure diagnosis.
        try {
            if (logsDir != null) {
                logsDir.mkdirs();
                java.nio.file.Files.writeString(
                        new File(logsDir, "client-stdout.log").toPath(), getStdoutLog());
                java.nio.file.Files.writeString(
                        new File(logsDir, "client-stderr.log").toPath(), getStderrLog());
                java.nio.file.Path latest = clientModDir.toPath().resolve("run").resolve("logs").resolve("latest.log");
                if (java.nio.file.Files.exists(latest)) {
                    java.nio.file.Files.copy(latest,
                            new File(logsDir, "client-latest.log").toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (Exception ignored) {
        }
    }
}
