package com.pyjavabridge.client.sandbox;

import com.pyjavabridge.client.ClientDiagnostics;
import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import net.minecraft.client.MinecraftClient;

public class SandboxProcess {
    private final String name;
    private final String kind;
    private final String source;
    private final byte[] wasm;
    private final Map<String, Object> metadata;
    private Process process;
    private BufferedWriter stdin;
    private BlockingQueue<String> outQueue = new LinkedBlockingQueue<>(2048);
    private BlockingQueue<String> controlQueue = new LinkedBlockingQueue<>(1024);
    private Thread stdoutThread;
    private Thread writerThread;
    private Thread watchdogThread;
    private Consumer<Map<String, Object>> messageHandler;
    private Consumer<Integer> exitHandler;
    private final ConcurrentHashMap<Object, java.util.concurrent.CompletableFuture<Map<String, Object>>> pendingResults = new ConcurrentHashMap<>();
    private volatile long lastHeartbeat = System.currentTimeMillis();
    private volatile boolean running = false;
    private final AtomicBoolean stopped = new AtomicBoolean(false);
    private long lastFrame = 0;
    private long lastTick = 0;

    public SandboxProcess(String name, String kind, String source, byte[] wasm, Map<String, Object> metadata) {
        this.name = name;
        this.kind = kind;
        this.source = source;
        this.wasm = wasm;
        this.metadata = metadata;
    }

    public void setMessageHandler(Consumer<Map<String, Object>> h) {
        this.messageHandler = h;
    }

    public void setExitHandler(Consumer<Integer> h) {
        this.exitHandler = h;
    }

    public void start() throws IOException {
        List<String> cmd = buildCommand();
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(false);
        try {
            File tmpDir = new File(MinecraftClient.getInstance().runDirectory, "pjb_client_sandbox");
            tmpDir.mkdirs();
            pb.environment().put("PJB_SANDBOX_TMP", tmpDir.getAbsolutePath());
        } catch (Exception ignored) {
        }
        process = pb.start();
        ClientDiagnostics.info("Sandbox process started: name={} pid={} kind={}", name, process.pid(), kind);
        stdin = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
        running = true;

        stdoutThread = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    try {
                        Object parsed = SandboxJson.parse(line);
                        if (parsed instanceof Map) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> map = (Map<String, Object>) parsed;
                            if ("heartbeat".equals(map.get("type"))) {
                                lastHeartbeat = System.currentTimeMillis();
                                continue;
                            }
                            if ("result".equals(map.get("type")) && map.containsKey("id")) {
                                // Results handled by writer/handler
                            }
                            if (messageHandler != null) {
                                messageHandler.accept(map);
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception ignored) {
            }
            onExit();
        });
        stdoutThread.setDaemon(true);
        stdoutThread.setName("pjb-sandbox-stdout-" + name);
        stdoutThread.start();

        Thread stderrThread = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    ClientDiagnostics.info("[PJB:{}:stderr] {}", name, line);
                }
            } catch (Exception ignored) {
            }
        });
        stderrThread.setDaemon(true);
        stderrThread.start();

        writerThread = new Thread(() -> {
            try {
                // send init
                Map<String, Object> init = new LinkedHashMap<>();
                init.put("type", "run");
                init.put("kind", kind);
                if ("wasm".equals(kind) && wasm != null) {
                    init.put("wasm", Base64.getEncoder().encodeToString(wasm));
                } else if ("wasm".equals(kind) && source != null) {
                    init.put("wasm", source);
                } else {
                    init.put("source", source == null ? "" : source);
                }
                if (metadata != null) init.put("metadata", metadata);
                writeLine(init);
                while (!stopped.get()) {
                    String msg = controlQueue.poll(50, TimeUnit.MILLISECONDS);
                    if (msg == null) {
                        msg = outQueue.poll();
                    }
                    if (msg != null) {
                        synchronized (stdin) {
                            stdin.write(msg);
                            stdin.newLine();
                            stdin.flush();
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        });
        writerThread.setDaemon(true);
        writerThread.setName("pjb-sandbox-writer-" + name);
        writerThread.start();

        watchdogThread = new Thread(() -> {
            while (!stopped.get()) {
                try {
                    Thread.sleep(2000);
                    if (System.currentTimeMillis() - lastHeartbeat > 15000 && running) {
                        PjbClientMod.LOGGER.warn("Sandbox {} heartbeat timeout, killing", name);
                        destroy();
                        break;
                    }
                } catch (InterruptedException e) {
                    break;
                }
            }
        });
        watchdogThread.setDaemon(true);
        watchdogThread.start();
    }

    private List<String> buildCommand() {
        List<String> cmd = new ArrayList<>();
        String javaBin = findJava();
        cmd.add(javaBin);
        cmd.add("-Xms16m");
        cmd.add("-Xmx128m");
        cmd.add("-XX:+UseSerialGC");
        try {
            File tmpDir = new File(MinecraftClient.getInstance().runDirectory, "pjb_client_native");
            tmpDir.mkdirs();
            cmd.add("-Djava.io.tmpdir=" + tmpDir.getAbsolutePath());
        } catch (Exception ignored) {
        }
        cmd.add("-cp");
        cmd.add(buildClasspath());
        cmd.add("com.pyjavabridge.client.sandbox.host.SandboxHost");
        return cmd;
    }

    private String findJava() {
        String javaHome = System.getProperty("java.home");
        if (javaHome != null) {
            File bin = new File(javaHome, "bin/java");
            if (bin.exists()) return bin.getAbsolutePath();
            File binExe = new File(javaHome, "bin/java.exe");
            if (binExe.exists()) return binExe.getAbsolutePath();
        }
        return "java";
    }

    private String buildClasspath() {
        try {
            ProtectionDomain pd = SandboxProcess.class.getProtectionDomain();
            if (pd != null && pd.getCodeSource() != null) {
                File loc = new File(pd.getCodeSource().getLocation().toURI());
                if (loc.isFile()) {
                    return loc.getAbsolutePath();
                }
            }
        } catch (Exception ignored) {
        }
        String cp = System.getProperty("java.class.path");
        return cp == null ? "" : cp;
    }

    public void send(Map<String, Object> msg) {
        try {
            String line = SandboxJson.stringify(msg);
            controlQueue.offer(line);
        } catch (Exception ignored) {
        }
    }

    public void sendEvent(Map<String, Object> msg) {
        String type = String.valueOf(msg.get("event"));
        long now = System.currentTimeMillis();
        if ("tick".equals(type)) {
            if (now - lastTick < 50) return;
            lastTick = now;
        }
        if ("frame".equals(type)) {
            if (now - lastFrame < 16) return;
            lastFrame = now;
        }
        try {
            String line = SandboxJson.stringify(msg);
            if (!outQueue.offer(line)) {
                outQueue.poll();
                outQueue.offer(line);
            }
        } catch (Exception ignored) {
        }
    }

    public void sendResult(Object id, Map<String, Object> result) {
        if (id == null) return;
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("type", "result");
        msg.put("id", id);
        msg.putAll(result);
        try {
            String line = SandboxJson.stringify(msg);
            controlQueue.offer(line);
        } catch (Exception ignored) {
        }
    }

    private void writeLine(Map<String, Object> msg) throws IOException {
        String line = SandboxJson.stringify(msg);
        synchronized (stdin) {
            stdin.write(line);
            stdin.newLine();
            stdin.flush();
        }
    }

    private void onExit() {
        if (stopped.getAndSet(true)) return;
        running = false;
        if (exitHandler != null) {
            int code = -1;
            try {
                if (process != null) code = process.exitValue();
            } catch (Exception ignored) {
            }
            exitHandler.accept(code);
        }
    }

    public void destroy() {
        stopped.set(true);
        try {
            if (stdin != null) stdin.close();
        } catch (Exception ignored) {
        }
        if (process != null) {
            try {
                process.destroy();
                process.waitFor(500, TimeUnit.MILLISECONDS);
            } catch (Exception ignored) {
            }
            try {
                process.destroyForcibly();
            } catch (Exception ignored) {
            }
        }
        running = false;
    }

    public boolean isRunning() {
        return running && process != null && process.isAlive();
    }
}
