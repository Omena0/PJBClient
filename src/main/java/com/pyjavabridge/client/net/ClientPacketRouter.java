package com.pyjavabridge.client.net;

import capabilities.events_modules.network;
import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.runtime.ClientRuntime;
import com.pyjavabridge.client.capabilities.CapabilityRegistry;
import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.permissions.PermissionManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

public class ClientPacketRouter {
    private final CapabilityRegistry capabilityRegistry;
    private final CommandContext commandContext;
    private final PermissionManager permissions;

    public ClientPacketRouter(CapabilityRegistry capabilityRegistry, CommandContext commandContext,
            PermissionManager permissions) {
        this.capabilityRegistry = capabilityRegistry;
        this.commandContext = commandContext;
        this.permissions = permissions;
    }

    public java.util.Map<String, Object> invokeCapability(String capability, java.util.Map<String, Object> args) {
        commandContext.setGrantedCapabilities(permissions.snapshot());
        return capabilityRegistry.invoke(capability, commandContext, args == null ? java.util.Map.of() : args);
    }

    public byte[] route(byte[] frameBytes) throws IOException {
        FrameCodec.Frame frame = FrameCodec.decode(frameBytes);

        return switch (frame.packetType()) {
            case PacketTypes.COMMAND_REQUEST -> handleCommand(frame);
            case PacketTypes.PERMISSION_REQUEST -> handlePermissionRequest(frame);
            case PacketTypes.SCRIPT_REGISTER -> handleScriptRegister(frame);
            case PacketTypes.CUSTOM_DATA -> handleCustomData(frame);
            case PacketTypes.HELLO -> FrameCodec.encode(PacketTypes.HELLO_ACK, 0, frame.requestId(), Map.of(
                    "status", "ok",
                    "protocol", FrameCodec.PROTOCOL_VERSION
            ));
            default -> FrameCodec.encode(PacketTypes.ERROR, 0, frame.requestId(), Map.of(
                    "status", "fail",
                    "code", "UNKNOWN_PACKET",
                    "message", "Unsupported packet type"
            ));
        };
    }

    private byte[] handleCommand(FrameCodec.Frame frame) throws IOException {
        String capability = asString(frame.body().get("capability"));
        @SuppressWarnings("unchecked")
        Map<String, Object> args = frame.body().get("args") instanceof Map<?, ?> map
                ? (Map<String, Object>) map
                : Map.of();

        commandContext.setGrantedCapabilities(permissions.snapshot());
        Map<String, Object> response = capabilityRegistry.invoke(capability, commandContext, args);
        return FrameCodec.encode(PacketTypes.COMMAND_RESPONSE, 0, frame.requestId(), response);
    }

    private byte[] handlePermissionRequest(FrameCodec.Frame frame) throws IOException {
        Object values = frame.body().get("capabilities");
        List<String> requested = new ArrayList<>();
        if (values instanceof List<?> list) {
            for (Object value : list) {
                if (value != null) {
                    requested.add(String.valueOf(value));
                }
            }
        }

        String reason = frame.body().getOrDefault("reason", "") == null ? "" : String.valueOf(frame.body().getOrDefault("reason", ""));
        boolean rememberDefault = boolValue(frame.body().get("remember_prompt"), false);

        // Post a single-line, styled chat prompt and register a lightweight
        // permission prompt entry in the runtime. Clicking the action chips
        // triggers a client-side command which the client mod registers and
        // that sends a PERMISSION_DECISION packet back to the server. No
        // full-screen GUI is opened here.
        net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
        final int reqId = frame.requestId();

        String capsText = String.join(", ", requested);
        try {
            final MutableText message = Text.literal("")
                .append(Text.literal("==================================\n")
                    .styled(s -> s.withColor(Formatting.DARK_GRAY).withBold(true)))
                .append(Text.literal("Server Permission Request:\n")
                    .styled(s -> s.withColor(Formatting.WHITE).withBold(true)))
                .append(Text.literal("This server requests the following permissions:\n")
                    .styled(s -> s.withColor(Formatting.WHITE).withBold(true)))
                .append(Text.literal("- " + capsText + "\n")
                    .styled(s -> s.withColor(Formatting.WHITE).withBold(true)));

            Text accept = Text.literal("[ACCEPT]")
                .styled(s -> s.withClickEvent(new ClickEvent.RunCommand("/pjbperm " + reqId + " accept")).withColor(Formatting.GREEN).withBold(true));
            Text deny = Text.literal("[REJECT]")
                .styled(s -> s.withClickEvent(new ClickEvent.RunCommand("/pjbperm " + reqId + " deny")).withColor(Formatting.RED).withBold(true));

            message.append(Text.literal(" "));
            message.append(accept);
            message.append(Text.literal(" "));
            message.append(deny);
            message.append(Text.literal(" "));
            message.append(Text.literal("==================================")
                    .styled(s -> s.withColor(Formatting.DARK_GRAY).withBold(true)));

            if (mc != null && mc.inGameHud != null) {
                mc.execute(() -> {
                    try {
                        mc.inGameHud.getChatHud().addMessage(message);
                    } catch (Throwable t) {
                        // best-effort; ignore
                    }
                });
            }
        } catch (Throwable ignored) {
        }

        // Register a lightweight permission prompt so keyboard-driven responses
        // (Y/N) still work and so the client-side command can consult the
        // pending request data when composing the PERMISSION_DECISION frame.
        commandContext.runtime().showPermissionPrompt(reqId, requested, reason, rememberDefault, (allowed, remember) -> {
            try {
                if (allowed) {
                    permissions.setGrantedCapabilities(requested);
                    // Attempt to start any scripts that were waiting for these permissions
                    tryStartPendingScripts();
                }
            } catch (Throwable t) {
                // ignore
            }
        });

        // Reply will be sent from the client-side command handler (no local GUI).
        return null;
    }

    // Attempt to start any scripts that were held waiting for permission
    // after the granted capabilities changed. Scripts that were registered
    // with autoStart but lacked required capabilities are marked with
    // runtimeState().get("pending_auto_start") == true.
    private void tryStartPendingScripts() {
        var runtime = commandContext.runtime();
        var granted = permissions.snapshot();
        for (var entry : runtime.scripts().entrySet()) {
            ClientRuntime.RegisteredScript script = entry.getValue();
            if (script.running()) continue;
            Object pendingObj = script.runtimeState().get("pending_auto_start");
            if (!Boolean.TRUE.equals(pendingObj)) continue;

            Object declared = script.runtimeState().get("declared_capabilities");
            if (declared == null) {
                script.setRunning(true);
                script.runtimeState().remove("pending_auto_start");
                continue;
            }
            if (declared instanceof java.util.List<?> caps) {
                boolean all = true;
                for (Object c : caps) {
                    if (c == null || !granted.contains(String.valueOf(c))) { all = false; break; }
                }
                if (all) {
                    script.setRunning(true);
                    script.runtimeState().remove("pending_auto_start");
                }
            }
        }
    }

    private byte[] handleScriptRegister(FrameCodec.Frame frame) throws IOException {
        String name = asString(frame.body().get("name"));
        String source = asString(frame.body().get("source"));
        boolean autoStart = boolValue(frame.body().get("auto_start"), true);
        @SuppressWarnings("unchecked")
        Map<String, Object> metadata = frame.body().get("metadata") instanceof Map<?, ?> map
                ? (Map<String, Object>) map
                : Map.of();
        // Register the script but avoid auto-starting it immediately. We
        // will start it only if required capabilities are already granted
        // — otherwise mark it pending so it can be started when permissions
        // arrive.
        Map<String, Object> result = commandContext.runtime().registerScript(name, source, false, metadata);

        if (result != null && "ok".equals(result.get("status"))) {
            String scriptName = result.getOrDefault("script", name == null ? "" : name).toString();
            var script = commandContext.runtime().scripts().get(scriptName);
            if (script != null && autoStart) {
                Object declared = script.runtimeState().get("declared_capabilities");
                if (declared == null) {
                    script.setRunning(true);
                } else if (declared instanceof java.util.List<?> caps) {
                    var granted = permissions.snapshot();
                    boolean all = true;
                    for (Object c : caps) {
                        if (c == null || !granted.contains(String.valueOf(c))) { all = false; break; }
                    }
                    if (all) {
                        script.setRunning(true);
                    } else {
                        script.runtimeState().put("pending_auto_start", true);
                    }
                }
            }
        }

        return FrameCodec.encode(PacketTypes.SCRIPT_RESULT, 0, frame.requestId(), result);
    }

    private byte[] handleCustomData(FrameCodec.Frame frame) throws IOException {
        network.acceptIncomingData(commandContext.runtime(), frame.body());
        return FrameCodec.encode(PacketTypes.CUSTOM_DATA, 0, frame.requestId(), Map.of(
                "status", "ok",
                "received", true
        ));
    }

    private static String asString(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static boolean boolValue(Object value, boolean fallback) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value == null) {
            return fallback;
        }
        return "true".equalsIgnoreCase(String.valueOf(value));
    }
}
