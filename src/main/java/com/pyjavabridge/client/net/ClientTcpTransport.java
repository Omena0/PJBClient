package com.pyjavabridge.client.net;

import com.pyjavabridge.client.ClientDiagnostics;
import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.runtime.ClientRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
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
            return;
        }
        String host = hostOf(info.address);
        int minecraftPort = portOf(info.address);
        int port = minecraftPort + 1;
        serverKey = ServerStatusCache.key(host, minecraftPort);
        running.set(true);
        Thread thread = new Thread(() -> runSession(client, host, port), "pjb-tcp-session");
        thread.setDaemon(true);
        thread.start();
    }

    private void runSession(MinecraftClient client, String host, int port) {
        try (Socket newSocket = new Socket()) {
            newSocket.connect(new InetSocketAddress(host, port), 3000);
            newSocket.setSoTimeout(60000);
            OutputStream out = newSocket.getOutputStream();
            InputStream in = newSocket.getInputStream();
            socket = newSocket;
            output = out;
            Map<String, Object> statusBody = ServerStatusProbe.StatusHolder.get();
            String nonce = statusBody.get("_address") instanceof String address && address.equals(serverKey)
                    && statusBody.get("nonce") instanceof String value ? value : "";
            if (nonce.isEmpty()) {
                // The join-time probe is authoritative for availability but may not
                // have retained the nonce; request a fresh one on the same port.
                try (Socket statusSocket = new Socket()) {
                    statusSocket.connect(new InetSocketAddress(host, port), 3000);
                    statusSocket.setSoTimeout(3000);
                    TcpCodec.writeFrame(statusSocket.getOutputStream(), TcpCodec.encode(PacketTypes.STATUS_REQUEST, 0, 1,
                            Map.of("client", Map.of("version", "pjb_client", "protocol", TcpCodec.TCP_PROTOCOL_VERSION))));
                    byte[] statusFrame = TcpCodec.readFrame(statusSocket.getInputStream());
                    TcpCodec.Decoded status = TcpCodec.decode(statusFrame);
                    if (status.body().get("nonce") instanceof String fresh) nonce = fresh;
                }
            }
            if (nonce.isEmpty()) throw new IOException("Server did not issue a session nonce");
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
                    TcpCodec.writeFrame(out, TcpCodec.encode(replyFrame.packetType(), replyFrame.flags(),
                            replyFrame.requestId(), replyFrame.body()));
                }
            }
        } catch (Exception ex) {
            if (running.get()) ClientDiagnostics.warn("TCP session ended: " + ex.getMessage());
        } finally {
            bound = false;
            running.set(false);
            connecting.set(false);
            try {
                if (socket != null) socket.close();
            } catch (IOException ignored) {
            }
            socket = null;
            output = null;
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
}
