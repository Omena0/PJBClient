package com.pyjavabridge.client.net;

import com.pyjavabridge.client.ClientDiagnostics;
import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.runtime.ClientRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/** proto-v2 play-session TCP transport. Logical packets remain identical. */
public final class ClientTcpTransport {
    private final ClientPacketRouter router;
    private final ClientRuntime runtime;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean connecting = new AtomicBoolean(false);
    private volatile Socket socket;
    private volatile OutputStream output;
    private volatile boolean bound;
    private volatile String serverKey = "";
    private final Object sessionNonceLock = new Object();
    private volatile String pendingSessionNonce;

    public ClientTcpTransport(ClientPacketRouter router, ClientRuntime runtime) {
        this.router = router;
        this.runtime = runtime;
    }

    public boolean isBound() {
        return bound && socket != null && !socket.isClosed();
    }

    public String serverKey() {
        return serverKey;
    }

    public void connect(MinecraftClient client) {
        if (client == null || client.getCurrentServerEntry() == null || isBound()) return;
        if (!connecting.compareAndSet(false, true)) return;
        com.pyjavabridge.client.ClientDiagnostics.info("TCP connect requested for " + client.getCurrentServerEntry().address);
        ServerInfo info = client.getCurrentServerEntry();
        ServerStatusCache.Entry cached = ServerStatusCache.get(ServerStatusCache.key(hostOf(info.address), portOf(info.address)));
        if (cached != null && cached.state() != ServerStatusCache.State.SUPPORTED) {
            ClientDiagnostics.info("Skipping TCP session: cached state " + cached.state() + " for " + info.address);
            connecting.set(false);
            return;
        }
        String host = hostOf(info.address);
        int minecraftPort = portOf(info.address);
        int port = minecraftPort + 1;
        serverKey = ServerStatusCache.key(host, minecraftPort);
        if (com.pyjavabridge.client.ClientServerSettings.isDisabled(serverKey)) {
            connecting.set(false);
            return;
        }
        running.set(true);
        Thread thread = new Thread(() -> runSession(client, host, port), "pjb-tcp-session");
        thread.setDaemon(true);
        thread.start();
    }

    private void runSession(MinecraftClient client, String host, int port) {
        int maxRetries = com.pyjavabridge.client.DeveloperConfig.tcpMaxRetries();
        long delay = 500L;
        try {
            for (int attempt = 0; attempt <= maxRetries && running.get(); attempt++) {
                if (attempt > 0) {
                    ClientDiagnostics.info("Retrying TCP session in " + delay + "ms (attempt " + attempt + "/" + maxRetries + ")");
                    Thread.sleep(delay);
                    delay = Math.min(delay * 2, 5_000L);
                }
                if (runSessionAttempt(client, host, port)) return;
                if (client.getNetworkHandler() == null || client.getCurrentServerEntry() == null) return;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            bound = false;
            running.set(false);
            connecting.set(false);
        }
    }

    private boolean runSessionAttempt(MinecraftClient client, String host, int port) {
        try {
            String nonce = requestSessionNonce(client);
            if (nonce == null || nonce.isEmpty()) {
                throw new IOException("Server did not provide a session token over the Minecraft connection");
            }
            try (Socket newSocket = new Socket()) {
            newSocket.connect(new InetSocketAddress(host, port),
                    com.pyjavabridge.client.DeveloperConfig.tcpConnectTimeoutMs());
            newSocket.setSoTimeout(60000);
            OutputStream out = newSocket.getOutputStream();
            InputStream in = newSocket.getInputStream();
            socket = newSocket;
            output = out;
            Map<String, Object> hello = new LinkedHashMap<>();
            hello.put("name", client.getSession() == null ? "" : client.getSession().getUsername());
            hello.put("uuid", client.getSession() == null ? UUID.randomUUID().toString() : client.getSession().getUuidOrNull() == null
                    ? UUID.randomUUID().toString() : client.getSession().getUuidOrNull().toString());
            hello.put("nonce", nonce);
            hello.put("client_version", "pjb_client");
            hello.put("protocol", TcpCodec.TCP_PROTOCOL_VERSION);
            TcpCodec.writeFrame(out, TcpCodec.encode(PacketTypes.SESSION_HELLO, 0, 1, hello));
            byte[] response = TcpCodec.readFrame(in);
            if (response == null) throw new IOException("Server closed during session bind");
            TcpCodec.Decoded decoded = TcpCodec.decode(response);
            Map<String, Object> body = decoded.body() == null ? Map.of() : decoded.body();
            if (decoded.packetType() != PacketTypes.SESSION_BIND || !"ok".equals(String.valueOf(body.get("status")))) {
                throw new IOException("Session bind failed: " + body);
            }
            bound = true;
            ScheduledExecutorService heartbeat = startHeartbeat(out);
            if (PjbClientMod.networkBridge() != null) {
                PjbClientMod.networkBridge().markServerContacted();
            }
            ClientDiagnostics.info("TCP play session bound for " + hello.get("name"));
            ClientDiagnostics.scriptInfo("Connected over proto-v2 TCP.");
            while (running.get() && !newSocket.isClosed()) {
                byte[] frame = TcpCodec.readFrame(in);
                if (frame == null) break;
                TcpCodec.Decoded inbound = TcpCodec.decode(frame);
                if (inbound.packetType() == PacketTypes.HEARTBEAT) continue;
                byte[] logical = FrameCodec.encode(inbound.packetType(), inbound.flags(), inbound.requestId(), inbound.body());
                byte[] reply = router.route(logical);
                if (reply != null && reply.length > 0) {
                    FrameCodec.Frame replyFrame = FrameCodec.decode(reply);
                    synchronized (out) {
                        TcpCodec.writeFrame(out, TcpCodec.encode(replyFrame.packetType(), replyFrame.flags(),
                                replyFrame.requestId(), replyFrame.body()));
                    }
                }
            }
            return true;
            }
        } catch (Exception ex) {
            if (running.get()) ClientDiagnostics.warn("TCP session attempt failed: " + ex.getMessage());
            return false;
        } finally {
            bound = false;
            stopHeartbeat();
            try {
                if (socket != null) socket.close();
            } catch (IOException ignored) {
            }
            socket = null;
            output = null;
        }
    }

    public void acceptSessionNonce(String nonce) {
        if (nonce == null || !nonce.matches("[0-9a-f]{32}")) return;
        synchronized (sessionNonceLock) {
            pendingSessionNonce = nonce;
            sessionNonceLock.notifyAll();
        }
    }

    private String requestSessionNonce(MinecraftClient client) throws InterruptedException {
        synchronized (sessionNonceLock) {
            pendingSessionNonce = null;
        }
        client.execute(() -> {
            try {
                if (client.getNetworkHandler() != null) {
                    ClientPlayNetworking.send(new SessionTokenPayload(""));
                }
            } catch (Throwable ex) {
                ClientDiagnostics.warn("Could not request TCP session token: " + ex.getMessage());
            }
        });

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        synchronized (sessionNonceLock) {
            while (running.get() && pendingSessionNonce == null) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0L) break;
                long waitMs = Math.max(1L, Math.min(100L, TimeUnit.NANOSECONDS.toMillis(remaining)));
                sessionNonceLock.wait(waitMs);
            }
            String nonce = pendingSessionNonce;
            pendingSessionNonce = null;
            return nonce;
        }
    }

    public boolean send(int packetType, int flags, int requestId, Map<String, Object> body) {
        OutputStream out = output;
        if (!isBound() || out == null) return false;
        try {
            TcpCodec.writeFrame(out, TcpCodec.encode(packetType, flags, requestId, body));
            return true;
        } catch (IOException ex) {
            ClientDiagnostics.warn("TCP send failed: " + ex.getMessage());
            return false;
        }
    }

    public CompletableFuture<Map<String, Object>> sendCustomData(String channel, Map<String, Object> payload) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("channel", channel);
        body.put("payload", payload == null ? Map.of() : payload);
        send(PacketTypes.CUSTOM_DATA, 0, 0, body);
        return CompletableFuture.completedFuture(Map.of("status", "ok"));
    }

    public void disconnect() {
        running.set(false);
        bound = false;
        synchronized (sessionNonceLock) {
            pendingSessionNonce = null;
            sessionNonceLock.notifyAll();
        }
        Socket sock = socket;
        socket = null;
        output = null;
        try {
            if (sock != null) sock.close();
        } catch (IOException ignored) {
        }
    }

    public static String hostOf(String address) {
        if (address == null || address.isBlank()) return "localhost";
        String value = address.trim();
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            return end > 0 ? value.substring(1, end) : value;
        }
        int colon = value.indexOf(':');
        return colon > 0 ? value.substring(0, colon) : value;
    }

    public static int portOf(String address) {
        if (address == null || address.isBlank()) return 25565;
        String value = address.trim();
        int colon = value.lastIndexOf(':');
        if (colon > 0 && colon < value.length() - 1) {
            try {
                return Integer.parseInt(value.substring(colon + 1));
            } catch (NumberFormatException ignored) {
            }
        }
        return 25565;
    }

    private static final int HEARTBEAT_INTERVAL_SECONDS = 15;
    private volatile ScheduledExecutorService heartbeatExecutor;

    /**
     * Sends a HEARTBEAT frame every {@link #HEARTBEAT_INTERVAL_SECONDS} seconds. The server echoes
     * each one, so both sides see traffic well inside the read timeout and the server idle timeout.
     */
    private ScheduledExecutorService startHeartbeat(OutputStream out) {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "pjb-tcp-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleAtFixedRate(() -> {
            try {
                synchronized (out) {
                    TcpCodec.writeFrame(out, TcpCodec.encode(PacketTypes.HEARTBEAT, 0, 0, Map.of()));
                }
            } catch (IOException ex) {
                ClientDiagnostics.debug("TCP heartbeat failed: {}", ex.getMessage());
            }
        }, HEARTBEAT_INTERVAL_SECONDS, HEARTBEAT_INTERVAL_SECONDS, TimeUnit.SECONDS);
        heartbeatExecutor = executor;
        return executor;
    }

    private void stopHeartbeat() {
        ScheduledExecutorService executor = heartbeatExecutor;
        heartbeatExecutor = null;
        if (executor != null) executor.shutdownNow();
    }
}
