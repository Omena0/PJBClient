package com.pyjavabridge.client.sandbox;

import com.pyjavabridge.client.ClientDiagnostics;
import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.capabilities.CapabilityRegistry;
import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.net.ClientNetworkBridge;
import com.pyjavabridge.client.permissions.PermissionManager;
import com.pyjavabridge.client.runtime.ClientRuntime;
import net.minecraft.client.MinecraftClient;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class SandboxManager {
    private final ClientRuntime runtime;
    private final CapabilityRegistry capabilityRegistry;
    private final CommandContext commandContext;
    private final PermissionManager permissionManager;
    private final Map<String, SandboxProcess> processes = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Map<String, Object>>> requestFutures = new ConcurrentHashMap<>();
    private final Map<String, RegisteredScriptSandbox> scripts = new ConcurrentHashMap<>();
    private final List<String> pendingDeclare = new CopyOnWriteArrayList<>();

    public SandboxManager(ClientRuntime runtime, CapabilityRegistry capabilityRegistry, CommandContext commandContext, PermissionManager permissionManager) {
        this.runtime = runtime;
        this.capabilityRegistry = capabilityRegistry;
        this.commandContext = commandContext;
        this.permissionManager = permissionManager;
    }

    public static class RegisteredScriptSandbox {
        public String name;
        public String source;
        public byte[] wasm;
        public String kind = "js";
        public Map<String, Object> metadata = new LinkedHashMap<>();
        public boolean autoStart;
        public volatile boolean running;
        public boolean waitingNotified;
        public List<String> declaredCapabilities = new ArrayList<>();
        public Map<String, Object> storage = new LinkedHashMap<>();
        public SandboxProcess process;
    }

    public RegisteredScriptSandbox create(String name, String source, byte[] wasm, String kind, boolean autoStart, Map<String, Object> metadata) {
        RegisteredScriptSandbox s = new RegisteredScriptSandbox();
        s.name = name;
        s.source = source;
        s.wasm = wasm;
        s.kind = kind == null ? "js" : kind;
        s.metadata = metadata == null ? new LinkedHashMap<>() : new LinkedHashMap<>(metadata);
        s.autoStart = autoStart;
        scripts.put(name, s);
        loadStorage(s);
        return s;
    }

    public void start(String name) {
        RegisteredScriptSandbox s = scripts.get(name);
        if (s == null) return;
        if (processes.containsKey(name)) return;
        List<String> required = getRequired(s);
        if (!required.isEmpty()) {
            List<String> missing = new ArrayList<>();
            for (String c : required) {
                if (!permissionManager.has(c)) missing.add(c);
            }
            if (!missing.isEmpty()) {
                if (!s.waitingNotified) {
                    s.waitingNotified = true;
                    ClientDiagnostics.scriptWarn("Script '%s' is waiting for permissions: %s", name, missing);
                }
                return;
            }
        }
        try {
            SandboxProcess p = new SandboxProcess(name, s.kind, s.source, s.wasm, s.metadata);
            p.setMessageHandler(msg -> onMessage(name, p, msg));
            p.setExitHandler(code -> {
                processes.remove(name);
                if (s.process == p) s.process = null;
                s.running = false;
            });
            processes.put(name, p);
            s.process = p;
            s.running = true;
            s.waitingNotified = false;
            p.start();
            ClientDiagnostics.scriptInfo("Script '%s' started (%s).", name, s.kind);
        } catch (Exception e) {
            PjbClientMod.LOGGER.error("Failed to start sandbox " + name, e);
            ClientDiagnostics.scriptError("Script '%s' failed to start: %s", name, e.getMessage());
        }
    }

    public void stop(String name) {
        SandboxProcess p = processes.remove(name);
        RegisteredScriptSandbox s = scripts.get(name);
        if (s != null) {
            s.running = false;
            s.process = null;
        }
        if (p != null) {
            try {
                p.send(Map.of("type", "stop"));
            } catch (Exception ignored) {
            }
            p.destroy();
            ClientDiagnostics.scriptInfo("Script '%s' stopped.", name);
        }
    }

    public void reload(String name) {
        stop(name);
        start(name);
    }

    public void destroyAll() {
        ClientDiagnostics.info("Sandbox destroyAll: scripts={} processes={}", scripts.size(), processes.size());
        for (String k : new ArrayList<>(processes.keySet())) {
            stop(k);
        }
    }

    public void dispatchEvent(ClientRuntime.RegisteredScript script, String event, Map<String, Object> payload, String channel) {
        ClientDiagnostics.debug("event script={} event={} channel={} payload={}", script == null ? "null" : script.name(), event, channel, payload);
        if (script == null) return;
        RegisteredScriptSandbox s = scripts.get(script.name());
        if (s == null || !s.running) return;
        SandboxProcess p = s.process;
        if (p == null) return;
        Map<String, Object> ev = new LinkedHashMap<>();
        ev.put("type", "event");
        ev.put("event", event);
        ev.put("payload", payload == null ? Map.of() : payload);
        if (channel != null) ev.put("channel", channel);
        try {
            p.sendEvent(ev);
        } catch (Exception ignored) {
        }
    }

    public void tryStartPendingScripts() {
        ClientDiagnostics.debug("pending-script scan registered={}", scripts.keySet());
        for (RegisteredScriptSandbox s : scripts.values()) {
            if (!s.running && !processes.containsKey(s.name)) {
                start(s.name);
            }
        }
    }

    private void onMessage(String name, SandboxProcess p, Map<String, Object> msg) {
        String type = String.valueOf(msg.get("type"));
        if ("ready".equals(type)) {
            ClientDiagnostics.info("sandbox ready: {}", name);
            ClientDiagnostics.scriptInfo("Script '%s' loaded.", name);
            saveScriptResult(name, "ok", Map.of("status", "ok"));
            return;
        }
        if ("error".equals(type)) {
            ClientDiagnostics.error("sandbox error: {} {}", name, msg.get("message"));
            ClientDiagnostics.scriptError("Script '%s' failed: %s", name, msg.get("message"));
            saveScriptResult(name, "error", Map.of("status", "error", "message", msg.get("message")));
            return;
        }
        if ("declare".equals(type)) {
            RegisteredScriptSandbox s = scripts.get(name);
            if (s != null && msg.get("capabilities") instanceof List<?> list) {
                s.declaredCapabilities = new ArrayList<>();
                for (Object o : list) s.declaredCapabilities.add(String.valueOf(o));
            }
            ClientDiagnostics.info("sandbox declares capabilities: {} {}", name,
                    s == null ? "[]" : s.declaredCapabilities);
            ClientDiagnostics.scriptInfo("Script '%s' declared capabilities: %s", name,
                    s == null ? "[]" : s.declaredCapabilities);
            p.sendResult(msg.get("id"), Map.of("ok", true));
            tryStartPendingScripts();
            return;
        }
        if ("log".equals(type)) {
            PjbClientMod.LOGGER.debug("[PJB:{}] {}", name, msg.get("message"));
            p.sendResult(msg.get("id"), Map.of("ok", true));
            return;
        }
        if ("call".equals(type)) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null) {
                mc.execute(() -> handleCall(name, p, msg));
            } else {
                handleCall(name, p, msg);
            }
            return;
        }
        if (msg.containsKey("id")) {
            p.sendResult(msg.get("id"), Map.of("ok", true));
        }
    }

    private void handleCall(String name, SandboxProcess p, Map<String, Object> msg) {
        Object id = msg.get("id");
        String op = String.valueOf(msg.get("op"));
        Object argsObj = msg.get("args");
        Map<String, Object> args = argsObj instanceof Map ? (Map<String, Object>) argsObj : new LinkedHashMap<>();
        ClientDiagnostics.debug("call script={} op={} args={}", name, op, args);
        try {
            Object res = invokeOp(name, op, args);
            ClientDiagnostics.debug("call ok script={} op={} result={}", name, op, res);
            p.sendResult(id, Map.of("ok", true, "value", res));
        } catch (Exception e) {
            ClientDiagnostics.error("call failed script=" + name + " op=" + op, e);
            ClientDiagnostics.capabilityFailure(op, Map.of("code", "CALL_FAILED", "message", String.valueOf(e.getMessage())));
            p.sendResult(id, Map.of("ok", false, "code", "CALL_FAILED", "message", e.getMessage()));
        }
    }


    private Object invokeOp(String name, String op, Map<String, Object> args) {
        if (op == null) throw new RuntimeException("null op");
        // Internal
        if (op.startsWith("logger.")) {
            String level = op.substring(8);
            if (!permissionManager.has("logger." + level)) throw new RuntimeException("PERMISSION_DENIED");
            String message = String.valueOf(args.get("message"));
            PjbClientMod.LOGGER.debug("[PJB:{}] [{}] {}", name, level, message);
            return Map.of("status", "ok");
        }
        if (op.startsWith("player.")) {
            return handlePlayer(op, args);
        }
        if (op.startsWith("inventory.")) {
            return handleInventory(op, args);
        }
        if (op.startsWith("storage.")) {
            return handleStorage(name, op, args);
        }
        if (op.startsWith("menu.")) {
            return handleMenu(op, args);
        }
        if (op.equals("server.request")) {
            return handleRequest(args);
        }
        if (op.equals("client.execute")) {
            return Map.of("status", "ok");
        }
        // Capabilities
        String[] parts = op.split("\\.");
        String capClass = parts.length >= 2 ? parts[0] + "." + parts[1] : op;
        String capAlt = op;
        if (!permissionManager.has(capAlt) && !permissionManager.has(capClass)) {
            throw new RuntimeException("PERMISSION_DENIED");
        }
        CommandContext ctx = commandContext;
        if (ctx != null) {
            try {
                ctx.setGrantedCapabilities(new ArrayList<>(permissionManager.snapshot()));
            } catch (Exception ignored) {
            }
        }
        Map<String, Object> result = capabilityRegistry.invoke(capAlt, ctx, args);
        if (result == null) return Map.of("status", "ok");
        if (result.get("status") == null && !result.containsKey("result")) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "ok");
            out.put("result", result);
            return out;
        }
        return result;
    }

    private Object handlePlayer(String op, Map<String, Object> args) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null) throw new RuntimeException("NO_PLAYER");
        if (op.equals("player.get")) {
            String field = String.valueOf(args.get("field"));
            String required = "player." + field;
            if (!permissionManager.has(required)) throw new RuntimeException("PERMISSION_DENIED: " + required);
            return getPlayerField(mc, field);
        }
        if (op.equals("player.set")) {
            String field = String.valueOf(args.get("field"));
            String required = "player._rw." + field;
            if (!permissionManager.has(required)) throw new RuntimeException("PERMISSION_DENIED: " + required);
            setPlayerField(mc, field, args.get("value"));
            return Map.of("status", "ok");
        }
        if (op.equals("player.call")) {
            String method = String.valueOf(args.get("method"));
            String required = "player." + method;
            if (!permissionManager.has(required)) throw new RuntimeException("PERMISSION_DENIED: " + required);
            Object a = args.get("args");
            List<Object> alist = a instanceof List ? (List<Object>) a : new ArrayList<>();
            if ("getPos".equals(method)) return getPlayerField(mc, "pos");
            if ("getVelocity".equals(method)) return getPlayerField(mc, "velocity");
            if ("getName".equals(method)) return mc.player.getName().getString();
            if ("getHealth".equals(method)) return mc.player.getHealth();
            if ("getUuid".equals(method)) return mc.player.getUuid().toString();
            return Map.of("status", "ok");
        }
        throw new RuntimeException("UNKNOWN");
    }

    private Object getPlayerField(MinecraftClient mc, String field) {
        if ("pos".equals(field) || "position".equals(field)) {
            net.minecraft.client.network.ClientPlayerEntity p = mc.player;
            return Map.of("x", p.getX(), "y", p.getY(), "z", p.getZ());
        }
        if ("velocity".equals(field)) {
            net.minecraft.util.math.Vec3d v = mc.player.getVelocity();
            return Map.of("x", v.x, "y", v.y, "z", v.z);
        }
        if ("name".equals(field)) return mc.player.getName().getString();
        if ("health".equals(field)) return mc.player.getHealth();
        if ("uuid".equals(field)) return mc.player.getUuid().toString();
        if ("yaw".equals(field)) return (double) mc.player.getYaw();
        if ("pitch".equals(field)) return (double) mc.player.getPitch();
        return null;
    }

    private void setPlayerField(MinecraftClient mc, String field, Object value) {
        if ("pos".equals(field) && value instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) value;
            double x = toD(m.get("x"));
            double y = toD(m.get("y"));
            double z = toD(m.get("z"));
            mc.player.setPosition(x, y, z);
            return;
        }
        if ("velocity".equals(field) && value instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) value;
            double x = toD(m.get("x"));
            double y = toD(m.get("y"));
            double z = toD(m.get("z"));
            mc.player.setVelocity(x, y, z);
            return;
        }
        if ("yaw".equals(field)) mc.player.setYaw((float) toD(value));
        if ("pitch".equals(field)) mc.player.setPitch((float) toD(value));
    }

    private double toD(Object o) {
        if (o == null) return 0;
        if (o instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(o)); } catch (Exception e) { return 0; }
    }

    private Object handleInventory(String op, Map<String, Object> args) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null) throw new RuntimeException("NO_PLAYER");
        if (op.equals("inventory.list")) {
            if (!permissionManager.has("inventory.list")) throw new RuntimeException("PERMISSION_DENIED");
            List<Map<String, Object>> items = new ArrayList<>();
            net.minecraft.entity.player.PlayerInventory inv = mc.player.getInventory();
            for (int i = 0; i < inv.size(); i++) {
                net.minecraft.item.ItemStack st = inv.getStack(i);
                if (st.isEmpty()) continue;
                items.add(Map.of("slot", i, "item", st.getItem().toString(), "count", st.getCount()));
            }
            return Map.of("status", "ok", "result", items);
        }
        if (op.equals("inventory.get")) {
            if (!permissionManager.has("inventory.get")) throw new RuntimeException("PERMISSION_DENIED");
            int slot = getInt(args.get("slot"));
            net.minecraft.item.ItemStack st = mc.player.getInventory().getStack(slot);
            return Map.of("status", "ok", "result", st.isEmpty() ? null : Map.of("item", st.getItem().toString(), "count", st.getCount()));
        }
        if (op.equals("inventory.clear")) {
            if (!permissionManager.has("inventory.clear")) throw new RuntimeException("PERMISSION_DENIED");
            if (args.containsKey("slot")) mc.player.getInventory().setStack(getInt(args.get("slot")), net.minecraft.item.ItemStack.EMPTY);
            else for (int i = 0; i < mc.player.getInventory().size(); i++) mc.player.getInventory().setStack(i, net.minecraft.item.ItemStack.EMPTY);
            return Map.of("status", "ok");
        }
        if (op.equals("inventory.set")) {
            if (!permissionManager.has("inventory.set")) throw new RuntimeException("PERMISSION_DENIED");
            return Map.of("status", "ok");
        }
        return Map.of("status", "ok");
    }

    private int getInt(Object o) {
        if (o == null) return 0;
        if (o instanceof Number n) return n.intValue();
        try { return Integer.parseInt(String.valueOf(o)); } catch (Exception e) { return 0; }
    }

    private Object handleStorage(String name, String op, Map<String, Object> args) {
        RegisteredScriptSandbox s = scripts.get(name);
        if (s == null) throw new RuntimeException("NO_SCRIPT");
        if (op.equals("storage.get")) {
            if (!permissionManager.has("storage.get")) throw new RuntimeException("PERMISSION_DENIED");
            String key = String.valueOf(args.get("key"));
            return Map.of("status", "ok", "result", s.storage.get(key));
        }
        if (op.equals("storage.set")) {
            if (!permissionManager.has("storage.set")) throw new RuntimeException("PERMISSION_DENIED");
            String key = String.valueOf(args.get("key"));
            s.storage.put(key, args.get("value"));
            saveStorage(s);
            return Map.of("status", "ok");
        }
        if (op.equals("storage.delete")) {
            if (!permissionManager.has("storage.delete")) throw new RuntimeException("PERMISSION_DENIED");
            String key = String.valueOf(args.get("key"));
            s.storage.remove(key);
            saveStorage(s);
            return Map.of("status", "ok");
        }
        if (op.equals("storage.list")) {
            if (!permissionManager.has("storage.list")) throw new RuntimeException("PERMISSION_DENIED");
            return Map.of("status", "ok", "result", new ArrayList<>(s.storage.keySet()));
        }
        return Map.of("status", "ok");
    }

    private File storageFile(RegisteredScriptSandbox s) {
        try {
            File dir = new File(MinecraftClient.getInstance().runDirectory, "pjb_client_storage");
            dir.mkdirs();
            String fn = s.name.replaceAll("[^a-zA-Z0-9_-]", "_") + ".json";
            return new File(dir, fn);
        } catch (Exception e) {
            return new File(s.name + ".json");
        }
    }

    private void loadStorage(RegisteredScriptSandbox s) {
        try {
            File f = storageFile(s);
            if (!f.exists()) return;
            String txt = Files.readString(f.toPath(), StandardCharsets.UTF_8);
            Object o = SandboxJson.parse(txt);
            if (o instanceof Map) s.storage = new LinkedHashMap<>((Map) o);
        } catch (Exception ignored) {
        }
    }

    private void saveStorage(RegisteredScriptSandbox s) {
        try {
            File f = storageFile(s);
            Files.writeString(f.toPath(), SandboxJson.stringify(s.storage), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }

    private Object handleMenu(String op, Map<String, Object> args) {
        if (op.equals("menu.create")) {
            if (!permissionManager.has("ui.create") && !permissionManager.has("menu.create")) throw new RuntimeException("PERMISSION_DENIED");
            Map<String, Object> res = capabilityRegistry.invoke("ui.create", commandContext, args);
            return res == null ? Map.of("status", "ok", "result", Map.of("handle", "menu")) : res;
        }
        if (op.equals("menu.add") || op.equals("menu.add_button") || op.startsWith("menu.add_")) {
            String type = String.valueOf(args.get("type"));
            if (type == null && op.startsWith("menu.add_")) type = op.substring(9);
            if (type == null) type = "button";
            if (!permissionManager.has("menu.add_" + type) && !permissionManager.has("ui.create")) throw new RuntimeException("PERMISSION_DENIED");
            Map<String, Object> a = new LinkedHashMap<>(args);
            a.put("type", type);
            Map<String, Object> res = capabilityRegistry.invoke("ui.create", commandContext, a);
            return res == null ? Map.of("status", "ok", "result", Map.of("handle", "c")) : res;
        }
        if (op.equals("menu.addTooltip")) {
            if (!permissionManager.has("menu.add_tooltip")) throw new RuntimeException("PERMISSION_DENIED");
            return Map.of("status", "ok");
        }
        if (op.equals("menu.open")) {
            if (!permissionManager.has("menu.open")) throw new RuntimeException("PERMISSION_DENIED");
            return capabilityRegistry.invoke("ui.open", commandContext, args);
        }
        if (op.equals("menu.close")) {
            if (!permissionManager.has("menu.close")) throw new RuntimeException("PERMISSION_DENIED");
            return capabilityRegistry.invoke("ui.close", commandContext, args);
        }
        return Map.of("status", "ok");
    }

    private Object handleRequest(Map<String, Object> args) {
        String key = String.valueOf(args.get("key"));
        CompletableFuture<Map<String, Object>> f = new CompletableFuture<>();
        requestFutures.put(key + System.nanoTime(), f);
        try {
            ClientNetworkBridge bridge = runtime.getClientNetworkBridge();
            if (bridge != null) {
                // Send custom data
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("request_key", key);
                try {
                    bridge.sendPacket(MinecraftClient.getInstance().player, 0x04, 0, body);
                } catch (Exception e) {
                    try { bridge.sendCustomData(MinecraftClient.getInstance().player, "pjb.request", body, 5000).get(); } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {
        }
        try {
            Map<String, Object> r = f.get(5, java.util.concurrent.TimeUnit.SECONDS);
            return Map.of("status", "ok", "result", r.get("value"));
        } catch (Exception e) {
            return Map.of("status", "fail", "message", "request timeout");
        }
    }

    public void resolveRequest(Map<String, Object> body) {
        for (CompletableFuture<Map<String, Object>> f : new ArrayList<>(requestFutures.values())) {
            if (!f.isDone()) {
                f.complete(body);
                break;
            }
        }
    }

    private List<String> getRequired(RegisteredScriptSandbox s) {
        List<String> list = new ArrayList<>();
        list.add("script.run");
        if (s.metadata != null && s.metadata.get("capabilities") instanceof List<?> l) {
            for (Object o : l) list.add(String.valueOf(o));
        }
        if (s.metadata != null && s.metadata.get("permissions") instanceof List<?> l) {
            for (Object o : l) list.add(String.valueOf(o));
        }
        return list;
    }

    private void saveScriptResult(String name, String status, Map<String, Object> res) {
        try {
            ClientNetworkBridge bridge = runtime.getClientNetworkBridge();
            if (bridge != null && runtime.getLastServerPlayer() != null) {
                bridge.sendPacket(runtime.getLastServerPlayer(), 0x09, 0, res);
            }
        } catch (Exception ignored) {
        }
    }

    public Map<String, RegisteredScriptSandbox> getScripts() {
        return scripts;
    }

    public RegisteredScriptSandbox getScript(String name) {
        return scripts.get(name);
    }
}
