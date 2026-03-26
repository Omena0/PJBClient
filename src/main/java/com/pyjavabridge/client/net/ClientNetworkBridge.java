package com.pyjavabridge.client.net;

import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.runtime.ClientRuntime;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class ClientNetworkBridge {
    private final ClientPacketRouter router;
    private final ClientRuntime runtime;

    private volatile boolean connected;

    public ClientNetworkBridge(ClientPacketRouter router, ClientRuntime runtime) {
        this.router = router;
        this.runtime = runtime;
    }

    public void initialize() {
        PayloadTypeRegistry.playS2C().register(BridgePayload.ID, BridgePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(BridgePayload.ID, BridgePayload.CODEC);

        ClientPlayNetworking.registerGlobalReceiver(BridgePayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                try {
                    byte[] in = payload.data();
                    try {
                        int max = Math.min(32, in.length);
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < max; i++) {
                            sb.append(String.format("%02X", in[i] & 0xFF));
                            if (i < max - 1) sb.append(' ');
                        }
                        if (in.length > max) sb.append("...");
                        PjbClientMod.LOGGER.info("Received client_mod packet S2C len=" + in.length + " payload_hex=" + sb.toString());
                    } catch (Throwable t) {
                        PjbClientMod.LOGGER.info("Received client_mod packet S2C len=" + in.length);
                    }

                    byte[] out = router.route(in);
                    if (out != null && out.length > 0) {
                        try {
                            int max2 = Math.min(32, out.length);
                            StringBuilder sb2 = new StringBuilder();
                            for (int i = 0; i < max2; i++) {
                                sb2.append(String.format("%02X", out[i] & 0xFF));
                                if (i < max2 - 1) sb2.append(' ');
                            }
                            if (out.length > max2) sb2.append("...");
                            PjbClientMod.LOGGER.info("Routing produced response len=" + out.length + " payload_hex=" + sb2.toString());
                        } catch (Throwable t) {
                            PjbClientMod.LOGGER.info("Routing produced response len=" + out.length);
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
            try {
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
                            com.pyjavabridge.client.script.PJBScriptEngine.executeEvent(runtime, script, "disconnect", null, null);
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
        try {
            int max = Math.min(32, payload.length);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < max; i++) {
                sb.append(String.format("%02X", payload[i] & 0xFF));
                if (i < max - 1) sb.append(' ');
            }
            if (payload.length > max) sb.append("...");
            PjbClientMod.LOGGER.info("Sending client_mod C2S len=" + payload.length + " payload_hex=" + sb.toString());
        } catch (Throwable t) {
            PjbClientMod.LOGGER.info("Sending client_mod C2S len=" + payload.length);
        }
        ClientPlayNetworking.send(new BridgePayload(payload));
    }
}
