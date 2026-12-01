package capabilities.events_modules;

import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.LinkedHashMap;
import java.util.Map;

public final class network {
    private static final int MAX_AUDIO_CHUNK_BYTES = 1_000_000;

    private network() {
    }

    public static void acceptIncomingData(ClientRuntime runtime, Map<String, Object> body) {
        runtime.setLastIncomingCustomData(body);
        String incomingChannel = body == null || body.get("channel") == null ? "" : String.valueOf(body.get("channel"));
        boolean audioChannel = "audio_stream_chunk".equals(incomingChannel) || "audio_stream_control".equals(incomingChannel);
        if (!runtime.networkCustomRecvSubscribed() && !audioChannel) {
            return;
        }

        // Extract channel and payload from the incoming custom-data body so
        // we can dispatch it to local script handlers. Previously this code
        // enqueued an outbound event which routed the data back to the
        // server; scripts expect local event dispatch instead.
        try {
            String channel = null;
            Object payload = null;
            if (body != null) {
                Object ch = body.get("channel");
                if (ch != null) channel = String.valueOf(ch);
                payload = body.get("payload");
            }

            // Quick debug trace to help diagnose missing handler invocation.
            try {
                PjbClientMod.LOGGER.info("acceptIncomingData: channel={} payload={}", channel, payload);
            } catch (Throwable ignored) {}

            // If this is an audio stream control or chunk, handle locally.
            try {
                if ("audio_stream_control".equals(channel) && payload instanceof Map<?, ?> ctrl) {
                    Object cmdObj = ctrl.get("cmd");
                    String cmd = cmdObj == null ? "" : String.valueOf(cmdObj);
                    String sid = ctrl.get("stream_id") == null ? "" : String.valueOf(ctrl.get("stream_id"));
                    int sampleRate = ctrl.get("sample_rate") instanceof Number nr ? ((Number) nr).intValue() : 48000;
                    int channels = ctrl.get("channels") instanceof Number nc ? ((Number) nc).intValue() : 2;
                    if ("start".equalsIgnoreCase(cmd)) {
                        runtime.startAudioStream(sid, sampleRate, channels);
                        return;
                    }
                    if ("stop".equalsIgnoreCase(cmd)) {
                        runtime.stopAudioStream(sid);
                        return;
                    }
                }

                if ("audio_stream_chunk".equals(channel) && payload instanceof Map<?, ?> chunk) {
                    String sid = chunk.get("stream_id") == null ? "" : String.valueOf(chunk.get("stream_id"));
                    if (sid.isBlank()) {
                        PjbClientMod.LOGGER.warn("audio_stream_chunk dropped: missing stream_id");
                        return;
                    }

                    Object data = chunk.get("data");
                    if (data instanceof byte[] bytes) {
                        runtime.pushAudioStreamChunk(sid, bytes);
                        return;
                    }

                    if (data instanceof java.util.List<?> list) {
                        if (list.size() > MAX_AUDIO_CHUNK_BYTES) {
                            PjbClientMod.LOGGER.warn("audio_stream_chunk dropped: payload too large for stream {} ({} bytes)", sid, list.size());
                            return;
                        }

                        byte[] decoded = new byte[list.size()];
                        boolean valid = true;
                        for (int i = 0; i < list.size(); i++) {
                            Object b = list.get(i);
                            if (!(b instanceof Number n)) {
                                valid = false;
                                break;
                            }
                            decoded[i] = (byte) (n.intValue() & 0xFF);
                        }
                        if (valid) {
                            runtime.pushAudioStreamChunk(sid, decoded);
                            return;
                        }
                    }

                    // Fallback: accept Base64-encoded string payloads when
                    // the transport is JSON-only or when the sender encoded
                    // binary as text. Decode and push.
                    Object b64 = chunk.get("data_b64");
                    if (b64 instanceof String sb64) {
                        try {
                            byte[] decoded = java.util.Base64.getDecoder().decode(sb64);
                            runtime.pushAudioStreamChunk(sid, decoded);
                            return;
                        } catch (IllegalArgumentException iae) {
                            PjbClientMod.LOGGER.warn("audio_stream_chunk dropped: invalid base64 for stream {}", sid);
                            return;
                        }
                    }

                    PjbClientMod.LOGGER.warn("audio_stream_chunk dropped: unsupported data payload for stream {}", sid);
                    return;
                }
            } catch (Exception ex) {
                PjbClientMod.LOGGER.warn("Failed to process custom_recv channel {}: {}", channel, ex.getMessage());
            }

            if (!runtime.networkCustomRecvSubscribed()) {
                return;
            }

            // Dispatch to all running scripts' handlers for the "custom_recv" event.
            if (runtime.getSandboxManager() != null) {
                try {
                    if (payload instanceof Map<?, ?> pm) {
                        for (var entry : runtime.scripts().entrySet()) {
                            runtime.getSandboxManager().dispatchEvent(entry.getValue(), "custom_recv", (Map<String, Object>) pm, channel);
                        }
                    }
                } catch (Throwable ignored) {}
            } else {
                for (var entry : runtime.scripts().entrySet()) {
                    ClientRuntime.RegisteredScript script = entry.getValue();
                    if (script == null || !script.running()) continue;
                }
            }
        } catch (Exception ex) {
            PjbClientMod.LOGGER.warn("Failed to accept incoming custom data: {}", ex.getMessage());
        }
    }

    public static Object custom_recv(CommandContext context, Map<String, Object> args) {
        boolean subscribe = true;
        if (args.get("subscribe") instanceof Boolean bool) {
            subscribe = bool;
        }

        if (subscribe) {
            context.runtime().setNetworkCustomRecvSubscribed(true);
            return ClientRuntime.ok(Map.of("subscribed", true));
        }

        return ClientRuntime.ok(Map.of("data", context.runtime().lastIncomingCustomData()));
    }
}
