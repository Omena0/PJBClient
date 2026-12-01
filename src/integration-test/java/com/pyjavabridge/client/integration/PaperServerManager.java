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
 * Manages a temporary Paper server process for integration testing.
 * The server is started in an isolated directory with the PyJavaBridge plugin
 * installed. Readiness is detected by scanning server log output for known
 * startup markers rather than fixed sleep durations.
 */
public class PaperServerManager implements AutoCloseable {
    private static final String STARTED_MARKER = "Done";
    private static final String ENABLED_MARKER = "PyJavaBridge";
    private static final String CHANNEL_MARKER = "Client mod TCP transport listening on";

    private final File serverDir;
    private final File paperJar;
    private final File pluginJar;
    private final int port;
    private final File logsDir;
    private Process process;
    private java.io.OutputStream stdinWriter;
    private final StringBuilder stdoutLog = new StringBuilder();
    private final StringBuilder stderrLog = new StringBuilder();
    private final AtomicBoolean ready = new AtomicBoolean(false);
    private Thread stdoutReader;
    private Thread stderrReader;

    public PaperServerManager(File serverDir, File paperJar, File pluginJar, int port, File logsDir) {
        this.serverDir = serverDir;
        this.paperJar = paperJar;
        this.pluginJar = pluginJar;
        this.port = port;
        this.logsDir = logsDir;
    }

    /**
     * Prepares the server directory: copies the Paper jar, plugin jar,
     * writes eula.txt, server.properties, and startup scripts.
     */
    public void prepare() throws IOException {
        serverDir.mkdirs();

        // Clean up stale world locks from previous runs (all dimensions)
        Files.walk(serverDir.toPath())
                .filter(p -> p.getFileName().toString().equals("session.lock"))
                .forEach(p -> { try { Files.delete(p); } catch (IOException ignored) {} });

        // Copy Paper jar
        Path paperDest = serverDir.toPath().resolve("paper.jar");
        Files.copy(paperJar.toPath(), paperDest, StandardCopyOption.REPLACE_EXISTING);

        // Create plugins directory and copy PyJavaBridge plugin
        Path pluginsDir = serverDir.toPath().resolve("plugins");
        Files.createDirectories(pluginsDir);
        Path pluginDest = pluginsDir.resolve("pyjavabridge.jar");
        Files.copy(pluginJar.toPath(), pluginDest, StandardCopyOption.REPLACE_EXISTING);

        // The harness server runs offline-mode (no Mojang auth). Opt in explicitly;
        // the plugin refuses client-mod sessions on offline servers by default.
        Path pluginDataDir = pluginsDir.resolve("PyJavaBridge");
        Files.createDirectories(pluginDataDir);
        Files.writeString(pluginDataDir.resolve("config.yml"),
                "client-mod:\n  tcp:\n    allow-offline-mode: true\n", StandardCharsets.UTF_8);

        // Write eula.txt
        Files.writeString(serverDir.toPath().resolve("eula.txt"), "eula=true\n");

        // Write server.properties
        StringBuilder props = new StringBuilder();
        props.append("server-port=").append(port).append("\n");
        props.append("online-mode=false\n");
        props.append("gamemode=survival\n");
        props.append("difficulty=peaceful\n");
        props.append("spawn-protection=0\n");
        props.append("enable-query=false\n");
        props.append("view-distance=4\n");
        props.append("simulation-distance=5\n");
        props.append("level-seed=12345\n");
        props.append("level-type=minecraft\\:flat\n");
        props.append("generate-structures=false\n");
        props.append("max-players=10\n");
        props.append("allow-flight=false\n");
        props.append("motd=PJB Integration Test Server\n");
        Files.writeString(serverDir.toPath().resolve("server.properties"), props.toString());

        // Write a start script
        String startScript = "#!/bin/sh\n" +
                "exec java -Xms256M -Xmx1G -jar paper.jar nogui\n";
        Path startScriptPath = serverDir.toPath().resolve("start.sh");
        Files.writeString(startScriptPath, startScript);
        startScriptPath.toFile().setExecutable(true);

    }

    public File getServerDir() {
        return serverDir;
    }

    public void start() throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add("java");
        cmd.add("-Xms256M");
        cmd.add("-Xmx1G");
        cmd.add("-Dpjb.testMode=true");
        cmd.add("-jar");
        cmd.add("paper.jar");
        cmd.add("nogui");

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(serverDir);
        pb.redirectErrorStream(false);

        process = pb.start();
        stdinWriter = process.getOutputStream();

        stdoutReader = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    synchronized (stdoutLog) {
                        stdoutLog.append(line).append("\n");
                    }
                    checkReadiness(line);
                }
            } catch (IOException ignored) {
            }
        }, "paper-stdout-reader");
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
        }, "paper-stderr-reader");
        stderrReader.setDaemon(true);
        stderrReader.start();
    }

    private void checkReadiness(String line) {
        if (line.contains(STARTED_MARKER) && line.contains(ENABLED_MARKER)) {
            ready.set(true);
        }
        if (line.contains(CHANNEL_MARKER)) {
            ready.set(true);
        }
    }

    /**
     * Sends a command to the server's stdin (e.g. "/pjbtest caseName requestId").
     */
    public void sendCommand(String command) throws IOException {
        if (stdinWriter != null && process != null && process.isAlive()) {
            stdinWriter.write((command + "\n").getBytes(StandardCharsets.UTF_8));
            stdinWriter.flush();
        }
    }

    /**
     * Waits for the server to signal readiness (plugin loaded, channel registered).
     * Returns true if ready within the timeout, false otherwise.
     */
    public boolean waitForReady(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (ready.get()) {
                return true;
            }
            if (process != null && !process.isAlive()) {
                return false;
            }
            Thread.sleep(200);
        }
        return ready.get();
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
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
