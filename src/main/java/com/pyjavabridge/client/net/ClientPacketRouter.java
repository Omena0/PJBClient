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
        try {
            return capabilityRegistry.invoke(capability, commandContext, args == null ? java.util.Map.of() : args);
        } catch (com.pyjavabridge.client.capabilities.CapabilityPermissionException denied) {
            return commandContext.fail(denied.getMessage(), "PERMISSION_DENIED");
        }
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
            case PacketTypes.SCRIPT_MANIFEST -> handleScriptManifest(frame);
            case PacketTypes.RESOURCE_MANIFEST -> handleResourceManifest(frame);
            case PacketTypes.RESOURCE_DATA -> handleResourceData(frame);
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
        Map<String, Object> response;
        try {
            response = capabilityRegistry.invoke(capability, commandContext, args);
        } catch (com.pyjavabridge.client.capabilities.CapabilityPermissionException denied) {
            response = commandContext.fail(denied.getMessage(), "PERMISSION_DENIED");
        }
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

        final int reqId = frame.requestId();
        java.util.Set<String> persisted = com.pyjavabridge.client.ClientPermissionStore.get(
                commandContext.runtime() == null ? "" : commandContext.runtime().getServerId());

        // Test mode and remembered grants bypass the UI, but still perform the
        // normal grant/start callback.
        if (com.pyjavabridge.client.PjbClientMod.TEST_MODE || persisted.containsAll(requested)) {
            permissions.setGrantedCapabilities(requested);
            try { if (sandboxManager != null) sandboxManager.tryStartPendingScripts(); } catch (Exception ignored) {}
            try { tryStartPendingScripts(); } catch (Exception ignored) {}
            com.pyjavabridge.client.PjbClientMod.sendPermissionDecision(reqId, true, requested);
            return null;
        }

        commandContext.runtime().showPermissionPrompt(reqId, requested, reason, rememberDefault, (allowed, remember) -> {
            try {
                if (allowed) {
                    permissions.setGrantedCapabilities(requested);
                    if (remember) {
                        com.pyjavabridge.client.ClientPermissionStore.remember(
                                commandContext.runtime() == null ? "" : commandContext.runtime().getServerId(), requested);
                    }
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

    private byte[] handleResourceManifest(FrameCodec.Frame frame) throws IOException {
        Object value = frame.body().get("resources");
        if (!(value instanceof List<?> resources)) return null;
        String server = commandContext.runtime() == null ? "" : commandContext.runtime().getServerId();
        List<String> missing = new ArrayList<>();
        for (Object item : resources) {
            if (!(item instanceof Map<?, ?> map)) continue;
            String name = asString(map.get("name"));
            String hash = asString(map.get("hash"));
            if (name == null || name.isBlank()) continue;
            com.pyjavabridge.client.net.ClientResourceCache.Entry cached =
                    com.pyjavabridge.client.net.ClientResourceCache.get(server, name);
            if (cached == null || hash == null || !hash.equals(cached.hash())) missing.add(name);
        }
        if (!missing.isEmpty()) {
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("names", missing);
            ClientNetworkBridge.sendRaw(FrameCodec.encode(PacketTypes.RESOURCE_REQUEST, 0, 0, request));
        }
        return null;
    }

    private byte[] handleResourceData(FrameCodec.Frame frame) {
        String server = commandContext.runtime() == null ? "" : commandContext.runtime().getServerId();
        String name = asString(frame.body().get("name"));
        String data = asString(frame.body().get("data"));
        String hash = asString(frame.body().get("hash"));
        String contentType = asString(frame.body().get("content_type"));
        if (name != null && data != null) {
            com.pyjavabridge.client.net.ClientResourceCache.put(server,
                    new com.pyjavabridge.client.net.ClientResourceCache.Entry(name, hash == null ? "" : hash,
                            contentType == null ? "application/octet-stream" : contentType, data));
        }
        return null;
    }

    private byte[] handleScriptManifest(FrameCodec.Frame frame) throws IOException {
        Object scriptsValue = frame.body().get("scripts");
        if (!(scriptsValue instanceof List<?> scripts)) {
            return FrameCodec.encode(PacketTypes.ERROR, 0, frame.requestId(), Map.of(
                    "status", "fail", "code", "INVALID_MANIFEST", "message", "scripts must be a list"));
        }
        String server = commandContext.runtime() == null ? "" : commandContext.runtime().getServerId();
        List<String> missing = new ArrayList<>();
        for (Object item : scripts) {
            if (!(item instanceof Map<?, ?> map)) continue;
            String name = asString(map.get("name"));
            String hash = asString(map.get("hash"));
            boolean auto = Boolean.parseBoolean(String.valueOf(map.get("auto_start")));
            Map<String, Object> metadata = coerceMap(map.get("metadata"));
            if (name == null || name.isBlank()) continue;
            com.pyjavabridge.client.net.ClientScriptCache.Entry cached =
                    com.pyjavabridge.client.net.ClientScriptCache.get(server, name);
            if (cached != null && hash != null && hash.equals(cached.hash())) {
                Map<String, Object> cachedBody = new LinkedHashMap<>();
                cachedBody.put("name", cached.name());
                cachedBody.put("source", cached.source());
                cachedBody.put("auto_start", cached.autoStart());
                try {
                    cachedBody.put("metadata", new com.google.gson.Gson().fromJson(cached.metadataJson(), Map.class));
                } catch (Exception ignored) {
                    cachedBody.put("metadata", Map.of());
                }
                route(FrameCodec.encode(PacketTypes.SCRIPT_REGISTER, 0, 0, cachedBody));
                ClientDiagnostics.info("script cache hit: " + name);
            } else {
                missing.add(name);
            }
        }
        if (!missing.isEmpty()) {
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("names", missing);
            ClientNetworkBridge.sendRaw(FrameCodec.encode(PacketTypes.SCRIPT_SOURCE_REQUEST, 0, 0, request));
        }
        return null;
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
            required.add("script.run");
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
            if (commandContext.runtime() != null && commandContext.runtime().getServerId() != null) {
                String server = commandContext.runtime().getServerId();
                com.pyjavabridge.client.net.ClientScriptCache.put(server,
                        new com.pyjavabridge.client.net.ClientScriptCache.Entry(
                                name, com.pyjavabridge.client.net.ClientScriptCache.hash(source), source,
                                new com.google.gson.Gson().toJson(metadata), autoStart));
            }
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
