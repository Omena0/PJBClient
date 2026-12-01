package com.pyjavabridge.client.net;

import capabilities.events_modules.network;
import com.pyjavabridge.client.ClientDiagnostics;
import com.pyjavabridge.client.DeveloperConfig;
import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.runtime.ClientRuntime;
import com.pyjavabridge.client.capabilities.CapabilityRegistry;
import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.permissions.PermissionManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import com.pyjavabridge.client.sandbox.SandboxManager;

public class ClientPacketRouter {
    private final CapabilityRegistry capabilityRegistry;
    private final CommandContext commandContext;
    private final PermissionManager permissions;
    private final SandboxManager sandboxManager;

    public ClientPacketRouter(CapabilityRegistry capabilityRegistry, CommandContext commandContext,
            PermissionManager permissions) {
        this(capabilityRegistry, commandContext, permissions, com.pyjavabridge.client.PjbClientMod.sandboxManager());
    }

    public ClientPacketRouter(CapabilityRegistry capabilityRegistry, CommandContext commandContext,
            PermissionManager permissions, SandboxManager sandboxManager) {
        this.capabilityRegistry = capabilityRegistry;
        this.commandContext = commandContext;
        this.permissions = permissions;
        this.sandboxManager = sandboxManager;
    }

    public java.util.Map<String, Object> invokeCapability(String capability, java.util.Map<String, Object> args) {
        commandContext.setGrantedCapabilities(new java.util.ArrayList<>(permissions.snapshot()));
        return capabilityRegistry.invoke(capability, commandContext, args == null ? java.util.Map.of() : args);
    }

    public byte[] route(byte[] frameBytes) throws IOException {
        FrameCodec.Frame frame = FrameCodec.decode(frameBytes);
        ClientDiagnostics.debug("frame type=0x{} req={} flags={} bodyKeys={} body={}",
                Integer.toHexString(frame.packetType()), frame.requestId(), frame.flags(),
                frame.body() == null ? "[]" : frame.body().keySet(), frame.body());

        return switch (frame.packetType()) {
            case PacketTypes.COMMAND_REQUEST -> handleCommand(frame);
            case PacketTypes.PERMISSION_REQUEST -> handlePermissionRequest(frame);
            case PacketTypes.SCRIPT_REGISTER -> handleScriptRegister(frame);
            case PacketTypes.CUSTOM_DATA -> handleCustomData(frame);
            case PacketTypes.STATUS_REQUEST -> FrameCodec.encode(PacketTypes.STATUS_RESPONSE, 0, frame.requestId(), Map.of(
                    "status", "ok", "protocol", TcpCodec.TCP_PROTOCOL_VERSION));
            case PacketTypes.HELLO -> FrameCodec.encode(PacketTypes.HELLO_ACK, 0, frame.requestId(), Map.of(
                    "status", "ok",
                    "protocol", FrameCodec.PROTOCOL_VERSION
            ));
            default -> {
                ClientDiagnostics.warn("Unknown client_mod packet type 0x{} body={}", Integer.toHexString(frame.packetType()), frame.body());
                yield FrameCodec.encode(PacketTypes.ERROR, 0, frame.requestId(), Map.of(
                        "status", "fail",
                        "code", "UNKNOWN_PACKET",
                        "message", "Unsupported packet type"
                ));
            }
        };
    }

    private byte[] handleCommand(FrameCodec.Frame frame) throws IOException {
        String capability = asString(frame.body().get("capability"));
        Map<String, Object> args = coerceMap(frame.body().get("args"));

        if (capability == null || capability.isBlank()) {
            ClientDiagnostics.scriptError("Capability request is missing a capability name (req=%s).", frame.requestId());
            Map<String, Object> invalid = commandContext.fail("Missing capability", "CAPABILITY_REQUIRED");
            return FrameCodec.encode(PacketTypes.COMMAND_RESPONSE, 0, frame.requestId(), invalid);
        }
        commandContext.setGrantedCapabilities(new java.util.ArrayList<>(permissions.snapshot()));
        ClientDiagnostics.debug("capability request {} args={} req={}", capability, args, frame.requestId());
        Map<String, Object> response = capabilityRegistry.invoke(capability, commandContext, args);
        Object status = response == null ? null : response.get("status");
        if ("ok".equals(status)) {
            ClientDiagnostics.capabilitySuccess(capability, response == null ? null : response.get("result"));
        } else {
            ClientDiagnostics.capabilityFailure(capability, response);
        }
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
        ClientDiagnostics.info("permission request: capabilities={} reason={} remember_default={} req={}",
                requested, reason, rememberDefault, frame.requestId());
        ClientDiagnostics.scriptInfo("Server requests permissions: %s. Use the chat buttons or /pjbperm %s accept|deny.",
                String.join(", ", requested), frame.requestId());

        // Grant permissions and start any pending sandbox scripts
        permissions.setGrantedCapabilities(requested);
        try { if (sandboxManager != null) sandboxManager.tryStartPendingScripts(); } catch (Exception ignored) {}
        try { tryStartPendingScripts(); } catch (Exception ignored) {}

        // Test mode: auto-accept the permission decision and skip the chat
        // prompt / manual click entirely.
        if (com.pyjavabridge.client.PjbClientMod.TEST_MODE) {
            com.pyjavabridge.client.PjbClientMod.sendPermissionDecision(frame.requestId(), true, requested);
            return null;
        }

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
                        try {
                            if (commandContext.runtime() != null) {
                                commandContext.runtime().dispatchChatEvent(message);
                            }
                        } catch (Throwable ignored) {}
                    } catch (Throwable t) {
                        // best-effort; ignore
                    }
                });
            }
        } catch (Throwable ignored) {
        }

        commandContext.runtime().showPermissionPrompt(reqId, requested, reason, rememberDefault, (allowed, remember) -> {
            try {
                if (allowed) {
                    permissions.setGrantedCapabilities(requested);
                    try { if (sandboxManager != null) sandboxManager.tryStartPendingScripts(); } catch (Exception ignored) {}
                    tryStartPendingScripts();
                }
            } catch (Throwable t) {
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
        SandboxManager sm = sandboxManager != null ? sandboxManager : com.pyjavabridge.client.PjbClientMod.sandboxManager();
        if (sm != null) {
            try { sm.tryStartPendingScripts(); } catch (Exception ignored) {}
        }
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
        ClientDiagnostics.info("script register: name={} auto_start={} metadata={} sourceLength={}",
                frame.body().get("name"), frame.body().get("auto_start"), frame.body().get("metadata"),
                frame.body().get("source") == null ? 0 : String.valueOf(frame.body().get("source")).length());
        String name = asString(frame.body().get("name"));
        String source = asString(frame.body().get("source"));
        boolean autoStart = boolValue(frame.body().get("auto_start"), true);
        Map<String, Object> metadata = coerceMap(frame.body().get("metadata"));

        String kind = "js";
        byte[] wasmBytes = null;
        if (metadata != null) {
            Object k = metadata.get("format");
            if (k == null) k = metadata.get("kind");
            if (k == null) k = metadata.get("language");
            if (k != null && "wasm".equalsIgnoreCase(String.valueOf(k))) kind = "wasm";
        }
        if ("wasm".equals(kind)) {
            Object wasm = frame.body().get("wasm");
            if (wasm instanceof byte[] b) wasmBytes = b;
            else if (wasm instanceof String s) {
                try { wasmBytes = java.util.Base64.getDecoder().decode(s); } catch (Exception ignored) { wasmBytes = null; }
            }
            if (wasmBytes == null && source != null) {
                try { wasmBytes = java.util.Base64.getDecoder().decode(source); source = null; } catch (Exception ignored) {}
            }
        }

        com.pyjavabridge.client.runtime.ClientRuntime runtime = commandContext.runtime();
        SandboxManager sm = sandboxManager != null ? sandboxManager : (runtime != null ? runtime.getSandboxManager() : com.pyjavabridge.client.PjbClientMod.sandboxManager());
        if (sm != null) {
            SandboxManager.RegisteredScriptSandbox s = sm.create(name, source, wasmBytes, kind, autoStart, metadata);
            List<String> required = new ArrayList<>();
            if (metadata != null && metadata.get("capabilities") instanceof List<?> l) {
                for (Object o : l) if (o != null) required.add(String.valueOf(o));
            }
            List<String> missing = new ArrayList<>();
            for (String c : required) {
                if (!permissions.has(c)) missing.add(c);
            }
            boolean allowed = missing.isEmpty();
            if (autoStart && allowed) {
                try { sm.start(name); } catch (Exception ignored) {}
            } else if (autoStart) {
                ClientDiagnostics.scriptWarn("Script '%s' is waiting for permissions: %s. Request them before/after registration.",
                        name, missing);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "ok");
            result.put("name", name);
            result.put("registered", true);
            result.put("started", autoStart && allowed);
            result.put("kind", kind);
            if (!missing.isEmpty()) result.put("missing_capabilities", missing);
            return FrameCodec.encode(PacketTypes.SCRIPT_RESULT, 0, frame.requestId(), result);
        }

        Map<String, Object> result = runtime.registerScript(name, source, false, metadata);
        if (result != null && "ok".equals(result.get("status"))) {
            String scriptName = result.getOrDefault("script", name == null ? "" : name).toString();
            var script = runtime.scripts().get(scriptName);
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
                } else {
                    script.setRunning(true);
                }
            }
        }
        return FrameCodec.encode(PacketTypes.SCRIPT_RESULT, 0, frame.requestId(), result);
    }

    private byte[] handleCustomData(FrameCodec.Frame frame) throws IOException {
        Map<String, Object> body = frame.body() == null ? Map.of() : frame.body();
        Object requestKeyObj = body.get("request_key");
        if (requestKeyObj instanceof String requestKey && !requestKey.isBlank()) {
            com.pyjavabridge.client.runtime.ClientRuntime runtime = commandContext.runtime();
            if (runtime != null && runtime.getSandboxManager() != null) {
                try { runtime.getSandboxManager().resolveRequest(body); } catch (Exception ignored) {}
            }
            if (sandboxManager != null) {
                try { sandboxManager.resolveRequest(body); } catch (Exception ignored) {}
            }
            return null;
        }

        commandContext.setGrantedCapabilities(new java.util.ArrayList<>(permissions.snapshot()));
        ClientDiagnostics.debug("custom data channel={} request_key={} keys={} body={}",
                body.get("channel"), body.get("request_key"), body.keySet(), body);
        network.acceptIncomingData(commandContext.runtime(), body);
        try {
            com.pyjavabridge.client.runtime.ClientRuntime runtime = commandContext.runtime();
            if (runtime != null && runtime.getSandboxManager() != null) {
                for (var entry : runtime.scripts().entrySet()) {
                    try {
                        String ch = body.get("channel") == null ? null : String.valueOf(body.get("channel"));
                        runtime.getSandboxManager().dispatchEvent(entry.getValue(), "custom_recv", body, ch);
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        return FrameCodec.encode(PacketTypes.CUSTOM_DATA, 0, frame.requestId(), Map.of(
                "status", "ok",
                "received", true
        ));
    }

    private static String asString(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static Map<String, Object> coerceMap(Object value) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (!(value instanceof Map<?, ?> map)) return out;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            out.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return out;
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
