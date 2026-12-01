package com.pyjavabridge.client.net;

import com.pyjavabridge.client.ClientDiagnostics;
import com.pyjavabridge.client.DeveloperConfig;
import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.runtime.ClientRuntime;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class ClientNetworkBridge {
    private static final java.util.concurrent.ConcurrentLinkedQueue<byte[]> outboundRaw = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final ClientPacketRouter router;
    private final ClientRuntime runtime;

    private volatile boolean connected;
    private volatile boolean serverContacted;
    private volatile long lastHelloMs;
    private ClientTcpTransport tcp;

    public ClientNetworkBridge(ClientPacketRouter router, ClientRuntime runtime) {
        this.router = router;
        this.runtime = runtime;
        this.tcp = new ClientTcpTransport(router, runtime);
        if (runtime != null) runtime.setClientNetworkBridge(this);
    }

    public ClientNetworkBridge(ClientPacketRouter router) {
        this(router, null);
    }

    public void initialize() {
        PayloadTypeRegistry.playS2C().register(BridgePayload.ID, BridgePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(BridgePayload.ID, BridgePayload.CODEC);

        ClientPlayNetworking.registerGlobalReceiver(BridgePayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                try {
                    byte[] in = payload.data();
                    serverContacted = true;
                    try {
                        PjbClientMod.LOGGER.debug("Received client_mod packet S2C len={} payload_hex={}", in.length, hexPreview(in, 32));
                    } catch (Exception t) {
                        PjbClientMod.LOGGER.debug("Received client_mod packet S2C len=" + in.length);
                    }

                    byte[] out = router.route(in);
                    if (out != null && out.length > 0) {
                        try {
                            PjbClientMod.LOGGER.debug("Routing produced response len={} payload_hex={}", out.length, hexPreview(out, 32));
                        } catch (Exception t) {
                            PjbClientMod.LOGGER.debug("Routing produced response len=" + out.length);
                        }

                        sendRaw(out);
                    }
                } catch (Exception ex) {
                    PjbClientMod.LOGGER.error("Failed to route client_mod packet", ex);
                }
            });
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            connected = true;
            ClientDiagnostics.info("client connected");
            if (client.getCurrentServerEntry() != null) {
                String address = client.getCurrentServerEntry().address;
                String key = ServerStatusCache.key(ClientTcpTransport.hostOf(address), ClientTcpTransport.portOf(address));
                runtime.setServerId(key);
                ServerStatusCache.Entry cached = ServerStatusCache.get(key);
                if (cached == null) {
                    ServerStatusProbe.probe(ClientTcpTransport.hostOf(address), ClientTcpTransport.portOf(address),
                                    DeveloperConfig.statusProbeTimeoutMs(), DeveloperConfig.statusPositiveTtlSeconds(),
                                    DeveloperConfig.statusNegativeTtlSeconds())
                            .thenAccept(entry -> {
                                if (entry.state() == ServerStatusCache.State.SUPPORTED) tcp.connect(client);
                                else ClientDiagnostics.info("proto-v2 unavailable for " + key + ": " + entry.state()
                                        + "; using plugin messages");
                            });
                } else if (cached.state() == ServerStatusCache.State.SUPPORTED) {
                    tcp.connect(client);
                    return;
                } else {
                    ClientDiagnostics.info("proto-v2 unavailable for " + key + ": " + cached.state() + "; using plugin messages");
                }
            }
            ClientDiagnostics.info("client connected; sending HELLO_ACK");
            ClientDiagnostics.scriptInfo("Connected; client mod session starting.");
            // Send the HELLO_ACK immediately, before any reflection-based
            // server-address derivation, so the server always learns about
            // this client promptly. The address-derived server id (best
            // effort) is refined afterwards.
            try {
                sendRaw(FrameCodec.encode(PacketTypes.HELLO_ACK, 0, 0, Map.of(
                        "status", "ok",
                        "protocol", FrameCodec.PROTOCOL_VERSION
                )));
            } catch (Exception ignored) {
            }
            try {
                // Attempt to derive a stable server identifier from the connection address.
                String serverAddr = null;
                try {
                    java.lang.reflect.Method getConn = handler.getClass().getMethod("getConnection");
                    Object conn = getConn.invoke(handler);
                    if (conn != null) {
                        java.lang.reflect.Method getAddr = conn.getClass().getMethod("getAddress");
                        Object addr = getAddr.invoke(conn);
                        if (addr != null) serverAddr = addr.toString();
                    }
                } catch (Throwable ignored) {}

                if (serverAddr == null && client != null) {
                    try {
                        java.lang.reflect.Method m = client.getClass().getMethod("getCurrentServerEntry");
                        Object entry = m.invoke(client);
                        if (entry != null) {
                            try {
                                java.lang.reflect.Method getAddress = entry.getClass().getMethod("address");
                                Object addr = getAddress.invoke(entry);
                                if (addr != null) serverAddr = addr.toString();
                            } catch (Throwable ignored) {
                                // some MC versions expose fields/methods differently; ignore
                            }
                        }
                    } catch (Throwable ignored) {}
                }

                if (serverAddr == null) serverAddr = "unknown";

                String serverHash;
                try {
                    java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
                    byte[] digest = md.digest(serverAddr.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < digest.length; i++) {
                        sb.append(String.format("%02x", digest[i] & 0xFF));
                    }
                    // use a shortened hex (first 32 chars) for filesystem-friendly id
                    serverHash = sb.toString().length() > 32 ? sb.toString().substring(0, 32) : sb.toString();
                } catch (Throwable t) {
                    serverHash = Integer.toHexString(serverAddr.hashCode());
                }

                try {
                    if (runtime != null) runtime.setServerId(serverHash);
                } catch (Throwable ignored) {}

                byte[] hello = FrameCodec.encode(PacketTypes.HELLO_ACK, 0, 0, Map.of(
                        "status", "ok",
                        "protocol", FrameCodec.PROTOCOL_VERSION
                ));
                sendRaw(hello);
            } catch (IOException ex) {
                PjbClientMod.LOGGER.error("Failed to send HELLO_ACK", ex);
            }
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            // mark disconnected early so tick/send loops stop
            connected = false;
            tcp.disconnect();
            ClientDiagnostics.info("client disconnected; resetting client mod state");
            ClientDiagnostics.scriptWarn("Disconnected; client scripts and UI were cleared.");
            serverContacted = false;
            lastHelloMs = 0L;

            // Run 'disconnect' event handlers for all running scripts, but
            // bound the total wait to 100ms. Each script's handler is
            // executed by the engine; use a short-lived executor so slow
            // handlers can't block the logout sequence.
            ExecutorService ex = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "pjb-disconnect-handler");
                t.setDaemon(true);
                return t;
            });

            Future<?> fut = ex.submit(() -> {
                try {
                    for (var entry : runtime.scripts().entrySet()) {
                        ClientRuntime.RegisteredScript script = entry.getValue();
                        if (script == null) continue;
                        try {
                            // Prefer user-provided handler; engine will no-op if absent
                            if (runtime.getSandboxManager() != null) {
                                runtime.getSandboxManager().dispatchEvent(script, "disconnect", null, null);
                            }
                        } catch (Throwable t) {
                            // swallow; we still want to attempt other scripts
                            PjbClientMod.LOGGER.warn("Script disconnect handler threw: {}", t.getMessage());
                        }
                    }
                } catch (Throwable t) {
                    // best-effort
                }
            });

            try {
                fut.get(100, TimeUnit.MILLISECONDS);
            } catch (TimeoutException te) {
                // handler exceeded allowed time; attempt to cancel and proceed
                fut.cancel(true);
                PjbClientMod.LOGGER.warn("Script disconnect handlers exceeded timeout and were cancelled");
            } catch (Exception exx) {
                // ignore other execution errors
            } finally {
                ex.shutdownNow();
            }

            // Ensure scripts are terminated and runtime cleaned up so no
            // further script activity occurs after logout.
            try {
                for (var entry : runtime.scripts().entrySet()) {
                    var s = entry.getValue();
                    if (s != null) s.setRunning(false);
                }
            } catch (Throwable ignored) {}

            try {
                runtime.scripts().clear();
                runtime.text2dComponents().clear();
                runtime.image2dComponents().clear();
                runtime.text3dComponents().clear();
                runtime.image3dComponents().clear();
                runtime.draw2dLines().clear();
                runtime.draw2dRects().clear();
                runtime.draw2dCircles().clear();
                runtime.draw3dLines().clear();
                runtime.draw3dRects().clear();
                runtime.draw3dBalls().clear();
                runtime.dynamicTextures().clear();
            } catch (Throwable ignored) {}
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!connected) {
                return;
            }

            // Re-announce HELLO periodically until the server has contacted
            // us, so a missed initial handshake (or a rejoin) self-heals.
            if (!serverContacted) {
                long now = System.currentTimeMillis();
                if (now - lastHelloMs >= 1000L) {
                    lastHelloMs = now;
                    try {
                        sendRaw(FrameCodec.encode(PacketTypes.HELLO_ACK, 0, 0, Map.of(
                                "status", "ok",
                                "protocol", FrameCodec.PROTOCOL_VERSION
                        )));
                    } catch (Exception ignored) {
                    }
                }
            }

            List<Map<String, Object>> outbound = runtime.drainOutboundData(32);
            for (Map<String, Object> body : outbound) {
                try {
                    sendRaw(FrameCodec.encode(PacketTypes.CUSTOM_DATA, 0, 0, body));
                } catch (IOException ex) {
                    PjbClientMod.LOGGER.error("Failed to send custom data frame", ex);
                }
            }
        });
    }

    public static void sendRaw(byte[] payload) {
        if (payload == null) {
            payload = new byte[0];
        }
        ClientNetworkBridge bridge = PjbClientMod.networkBridge();
        if (bridge != null && bridge.tcpTransport().isBound()) {
            try {
                FrameCodec.Frame frame = FrameCodec.decode(payload);
                bridge.tcpTransport().send(frame.packetType(), frame.flags(), frame.requestId(), frame.body());
                return;
            } catch (IOException ex) {
                ClientDiagnostics.warn("Failed to forward frame over TCP: " + ex.getMessage());
            }
        }
        try {
            PjbClientMod.LOGGER.debug("Sending client_mod C2S len={} payload_hex={}", payload.length, hexPreview(payload, 32));
        } catch (Exception t) {
            PjbClientMod.LOGGER.debug("Sending client_mod C2S len=" + payload.length);
        }
        ClientPlayNetworking.send(new BridgePayload(payload));
    }

    public ClientTcpTransport tcpTransport() {
        return tcp;
    }

    public void markServerContacted() {
        serverContacted = true;
    }

    /** Status payload captured by a probe, for server-list display/debugging. */
    public static java.util.Map<String, Object> lastServerStatus() {
        return ServerStatusProbe.StatusHolder.get();
    }

    public void sendPacket(net.minecraft.entity.player.PlayerEntity player, int packetType, int flags, Map<String, Object> body) {
        try {
            byte[] data = FrameCodec.encode(packetType, flags, 0, body == null ? Map.of() : body);
            sendRaw(data);
        } catch (Exception ignored) {
        }
    }

    public java.util.concurrent.CompletableFuture<Map<String, Object>> sendCustomData(net.minecraft.entity.player.PlayerEntity player, String channel, Map<String, Object> payload, long timeoutMs) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("channel", channel);
        body.put("payload", payload == null ? Map.of() : payload);
        try {
            byte[] data = FrameCodec.encode(PacketTypes.CUSTOM_DATA, 0, 0, body);
            sendRaw(data);
        } catch (Exception ignored) {
        }
        return java.util.concurrent.CompletableFuture.completedFuture(Map.of("status", "ok"));
    }

    private static String hexPreview(byte[] payload, int maxBytes) {
        if (payload == null || payload.length == 0) return "";
        int max = Math.max(0, Math.min(maxBytes, payload.length));
        StringBuilder sb = new StringBuilder(max * 3 + 3);
        for (int i = 0; i < max; i++) {
            sb.append(String.format("%02X", payload[i] & 0xFF));
            if (i < max - 1) sb.append(' ');
        }
        if (payload.length > max) sb.append("...");
        return sb.toString();
    }
}
