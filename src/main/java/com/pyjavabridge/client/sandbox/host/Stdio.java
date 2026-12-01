package com.pyjavabridge.client.sandbox.host;

import com.pyjavabridge.client.sandbox.SandboxJson;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class Stdio {
    private final BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    private final BufferedWriter out = new BufferedWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8));
    private final ConcurrentHashMap<Object, CompletableFuture<String>> pending = new ConcurrentHashMap<>();
    private final AtomicLong nextId = new AtomicLong(1);
    private volatile Thread reader;

    public void startReader(java.util.function.Consumer<Map<String, Object>> onMessage) {
        reader = new Thread(() -> {
            try {
                String line;
                while ((line = in.readLine()) != null) {
                    try {
                        Object parsed = SandboxJson.parse(line);
                        if (!(parsed instanceof Map)) {
                            continue;
                        }
                        @SuppressWarnings("unchecked")
                        Map<String, Object> map = (Map<String, Object>) parsed;
                        String type = String.valueOf(map.get("type"));
                        if ("result".equals(type) && map.containsKey("id")) {
                            Object id = map.get("id");
                            CompletableFuture<String> f = pending.remove(id);
                            if (f != null) {
                                f.complete(line);
                                continue;
                            }
                        }
                        onMessage.accept(map);
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception ignored) {
            }
        });
        reader.setDaemon(true);
        reader.setName("pjb-sandbox-reader");
        reader.start();
    }

    public String send(Map<String, Object> msg) {
        String type = String.valueOf(msg.get("type"));
        if ("ready".equals(type) || "error".equals(type) || "heartbeat".equals(type)) {
            write(msg);
            return "";
        }
        Object id = msg.get("id");
        if (id == null) {
            id = nextId.getAndIncrement();
            msg.put("id", id);
        }
        CompletableFuture<String> future = new CompletableFuture<>();
        pending.put(id, future);
        try {
            String line = SandboxJson.stringify(msg);
            synchronized (out) {
                out.write(line);
                out.newLine();
                out.flush();
            }
        } catch (IOException e) {
            pending.remove(id);
            throw new RuntimeException(e);
        }
        try {
            return future.get(30000, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            pending.remove(id);
            throw new RuntimeException("timeout");
        }
    }

    public void write(Map<String, Object> msg) {
        try {
            String line = SandboxJson.stringify(msg);
            synchronized (out) {
                out.write(line);
                out.newLine();
                out.flush();
            }
        } catch (IOException ignored) {
        }
    }

    public void sendError(String message) {
        write(Map.of("type", "error", "message", message == null ? "error" : message));
    }
}
