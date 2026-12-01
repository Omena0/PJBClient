package com.pyjavabridge.client.capabilities;

import com.pyjavabridge.client.ClientDiagnostics;
import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.runtime.ClientRuntime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class CapabilityRegistry {
    private final Map<String, CapabilityMethod> methods = new ConcurrentHashMap<>();

    public void register(String capability, CapabilityMethod method) {
        methods.put(capability, method);
    }

    // Reflection-based module auto-registration removed.
    // Capabilities should be registered explicitly via `register(...)`.

    public Map<String, Object> invoke(String capability, CommandContext context, Map<String, Object> rawArgs) {
        PjbClientMod.LOGGER.debug("Capability invoke: {} args={}", capability, rawArgs == null ? "{}" : rawArgs);
        if (capability == null || capability.isBlank()) {
            ClientDiagnostics.warn("Rejected blank capability name");
            return context.fail("Missing capability", "CAPABILITY_REQUIRED");
        }
        CapabilityMethod method = methods.get(capability);
        if (method == null) {
            ClientDiagnostics.warn("Unknown capability: {} (known={})", capability, methods.keySet());
            return context.fail("Unknown capability: " + capability, "CAPABILITY_NOT_FOUND");
        }

        if (!context.hasCapability(capability)) {
            ClientDiagnostics.warn("Permission denied for capability: {} granted={} required={}", capability, context.grantedCapabilities(), capability);
            return context.fail("Missing permission for capability: " + capability, "PERMISSION_DENIED");
        }

        try {
            Object decodedArgs = ArgTypeDecoder.decode(rawArgs == null ? Map.of() : rawArgs, context.handles());
            Map<String, Object> args = coerceMap(decodedArgs);

            // Normalize common argument shapes: many capabilities accept a
            // `pos` argument as a map with `x`/`y` keys but scripts commonly
            // pass a simple list [x, y]. Convert that list into a map so
            // capability implementations see a consistent shape.
            if (args != null) {
                Object pos = args.get("pos");
                if (pos instanceof java.util.List<?> list && list.size() >= 2) {
                    double x = toDouble(list.get(0));
                    double y = toDouble(list.get(1));
                    java.util.Map<String, Object> pmap = new java.util.LinkedHashMap<>();
                    pmap.put("x", x);
                    pmap.put("y", y);
                    args.put("pos", pmap);
                }
            }

            PjbClientMod.LOGGER.debug("Capability invoke normalized: {} args={}", capability, args == null ? "{}" : args);

            // Special-case handler for draw.2d.update so updates merge with
            // existing component state instead of unintentionally resetting
            // missing fields to defaults. This covers callers that omit
            // positional coordinates and expect a partial update.
            if ("draw.2d.update".equals(capability)) {
                try {
                    if (args == null) {
                        return context.fail("Missing args", "INVALID_ARGS");
                    }

                    String handle = resolveHandle(args.get("handle"));
                    if (handle == null) {
                        handle = resolveHandle(args.get("arg0"));
                    }
                    if (handle == null || handle.isBlank()) {
                        return context.fail("Missing handle", "HANDLE_REQUIRED");
                    }

                    var comps = context.runtime().text2dComponents();
                    var existing = comps.get(handle);
                    if (existing == null) {
                        return context.fail("Handle not found: " + handle, "HANDLE_NOT_FOUND");
                    }

                    double x = existing.x();
                    double y = existing.y();
                    double fontSize = existing.fontSize();
                    int color = existing.color();
                    String text = existing.text();

                    Object pos = args.get("pos");
                    if (pos instanceof java.util.Map<?,?> pm) {
                        if (pm.get("x") != null) x = toDouble(pm.get("x"));
                        if (pm.get("y") != null) y = toDouble(pm.get("y"));
                    }
                    if (args.get("x") != null) x = toDouble(args.get("x"));
                    if (args.get("y") != null) y = toDouble(args.get("y"));
                    if (args.get("font_size") != null) fontSize = toDouble(args.get("font_size"));
                    if (args.get("color") != null) {
                        Object c = args.get("color");
                        if (c instanceof Number cn) color = cn.intValue(); else try { color = Integer.parseInt(String.valueOf(c)); } catch (Exception ignored) {}
                    }
                    if (args.get("text") != null) text = String.valueOf(args.get("text"));

                    ClientRuntime.TextComponent2D nc = new ClientRuntime.TextComponent2D(text, x, y, fontSize, color);
                    comps.put(handle, nc);
                    return Map.of("status", "ok", "result", Map.of("updated", true, "handle", handle));
                } catch (Exception ex) {
                    return context.fail(ex.getMessage() == null ? "draw.2d.update failed" : ex.getMessage(), "CAPABILITY_EXECUTION_FAILED");
                }
            }

            Object result = method.invoke(context, args);
            if (result instanceof Map<?, ?> map) {
                return coerceMap(map);
            }
            return Map.of("status", "ok", "result", result);
        } catch (Exception ex) {
            ClientDiagnostics.error("capability exception: " + capability, ex);
            return context.fail(ex.getMessage() == null ? "Capability execution failed" : ex.getMessage(),
                    "CAPABILITY_EXECUTION_FAILED");
        }
    }

    private static Map<String, Object> coerceMap(Object value) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (!(value instanceof Map<?, ?> map)) return out;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            out.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return out;
    }

    private static double toDouble(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(v)); } catch (Exception ignored) { return 0.0; }
    }

    private static String resolveHandle(Object handleObj) {
        if (handleObj == null) return null;
        if (handleObj instanceof String hs) {
            return hs.isBlank() ? null : hs;
        }
        if (handleObj instanceof Map<?, ?> map) {
            Object direct = map.get("handle");
            if (direct == null) direct = map.get("base");
            if (direct != null) {
                String handle = String.valueOf(direct);
                return handle.isBlank() ? null : handle;
            }
        }
        return null;
    }
}
