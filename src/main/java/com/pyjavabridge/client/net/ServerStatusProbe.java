package com.pyjavabridge.client.net;

import com.pyjavabridge.client.ClientDiagnostics;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Connects to server-port + 1 once and records proto-v2 availability. */
public final class ServerStatusProbe {
    private ServerStatusProbe() {
    }

    public static CompletableFuture<ServerStatusCache.Entry> probe(String host, int minecraftPort,
            int timeoutMs, long positiveTtl, long negativeTtl) {
        String key = ServerStatusCache.key(host, minecraftPort);
        CompletableFuture<ServerStatusCache.Entry> future = new CompletableFuture<>();
        Thread thread = new Thread(() -> {
            long now = System.currentTimeMillis();
            int port = minecraftPort + 1;
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), timeoutMs);
                socket.setSoTimeout(timeoutMs);
                OutputStream out = socket.getOutputStream();
                InputStream in = socket.getInputStream();
                var mc = net.minecraft.client.MinecraftClient.getInstance();
                String username = mc == null || mc.getSession() == null ? "" : mc.getSession().getUsername();
                boolean hasSession = mc != null && mc.getSession() != null && mc.getSession().getUuidOrNull() != null;
                java.util.UUID clientUuid = hasSession ? mc.getSession().getUuidOrNull() : null;
                Map<String, Object> statusRequest = new LinkedHashMap<>();
                if (clientUuid != null) statusRequest.put("uuid", clientUuid.toString());
                statusRequest.put("username", username);
                statusRequest.put("client", Map.of(
                        "version", "pjb_client",
                        "protocol", TcpCodec.TCP_PROTOCOL_VERSION));
                TcpCodec.writeFrame(out, TcpCodec.encode(PacketTypes.STATUS_REQUEST, 0, 1, statusRequest));
                byte[] response = TcpCodec.readFrame(in);
                if (response == null) throw new IOException("Status connection closed without a response");
                TcpCodec.Decoded decoded = TcpCodec.decode(response);
                if (decoded.packetType() != PacketTypes.STATUS_RESPONSE) {
                    throw new IOException("Unexpected status packet type " + decoded.packetType());
                }
                Map<String, Object> body = decoded.body() == null ? Map.of() : decoded.body();
                Object protocolValue = body.get("protocol");
                int protocol = protocolValue instanceof Number number ? number.intValue() : -1;
                boolean hasSessionTokenChannel = body.get("features") instanceof java.util.List<?> features
                        && features.contains("session-token-channel");
                String incompatibility = protocol != TcpCodec.TCP_PROTOCOL_VERSION
                        ? "protocol-mismatch"
                        : hasSessionTokenChannel ? "" : "missing-session-token-channel";
                ServerStatusCache.State state = incompatibility.isEmpty()
                        ? ServerStatusCache.State.SUPPORTED : ServerStatusCache.State.INCOMPATIBLE;
                ServerStatusCache.Entry entry = new ServerStatusCache.Entry(
                        state, now, state == ServerStatusCache.State.SUPPORTED ? positiveTtl : negativeTtl,
                        port, protocol, incompatibility);
                ServerStatusCache.put(key, entry);
                StatusHolder.set(key, body, decoded.requestId());
                ClientDiagnostics.info("server-list probe " + key + " -> " + state + " protocol=" + protocol);
                future.complete(entry);
            } catch (IOException | RuntimeException ex) {
                ServerStatusCache.Entry entry = new ServerStatusCache.Entry(
                        ServerStatusCache.State.CLOSED, now, negativeTtl, port, -1, ex.getClass().getSimpleName());
                ServerStatusCache.put(key, entry);
                ClientDiagnostics.info("server-list probe " + key + " -> CLOSED (" + ex.getMessage() + ")");
                future.complete(entry);
            }
        }, "pjb-status-probe");
        thread.setDaemon(true);
        thread.start();
        return future;
    }

    /** Last successful custom status payload, used by the custom server-list UI. */
    public static final class StatusHolder {
        private static volatile Map<String, Object> lastBody = new LinkedHashMap<>();
        private static volatile long lastUpdatedMs;

        private StatusHolder() {
        }

        static void set(String key, Map<String, Object> body, int requestId) {
            Map<String, Object> copy = new LinkedHashMap<>(body == null ? Map.of() : body);
            copy.put("_address", key);
            copy.put("_request_id", requestId);
            lastBody = copy;
            lastUpdatedMs = System.currentTimeMillis();
        }

        public static Map<String, Object> get() {
            return lastBody;
        }

        public static long updatedAtMs() {
            return lastUpdatedMs;
        }
    }
}
