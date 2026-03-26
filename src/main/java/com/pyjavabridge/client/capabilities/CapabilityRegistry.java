package com.pyjavabridge.client.capabilities;

import com.pyjavabridge.client.PjbClientMod;
import com.pyjavabridge.client.runtime.ClientRuntime;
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
        PjbClientMod.LOGGER.info("Capability invoke: {} args={}", capability, rawArgs == null ? "{}" : rawArgs);
        CapabilityMethod method = methods.get(capability);
        if (method == null) {
            return context.fail("Unknown capability: " + capability, "CAPABILITY_NOT_FOUND");
        }

        if (!context.hasCapability(capability)) {
            return context.fail("Missing permission for capability: " + capability, "PERMISSION_DENIED");
        }

        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> args = (Map<String, Object>) ArgTypeDecoder.decode(rawArgs == null ? Map.of() : rawArgs,
                    context.handles());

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

            PjbClientMod.LOGGER.info("Capability invoke normalized: {} args={}", capability, args == null ? "{}" : args);

            // Special-case handler for draw.2d.update so updates merge with
            // existing component state instead of unintentionally resetting
            // missing fields to defaults. This covers callers that omit
            // positional coordinates and expect a partial update.
            if ("draw.2d.update".equals(capability)) {
                try {
                    if (args == null) return context.ok();
                    Object handleObj = args.get("handle");
                    if (handleObj == null) handleObj = args.get("arg0");
                    String handle = null;
                    if (handleObj instanceof String hs) handle = hs;
                    else if (handleObj instanceof java.util.Map<?,?> m && m.get("base") != null) handle = String.valueOf(m.get("base"));

                    if (handle == null && handleObj != null) {
                        // If decode produced the actual UI object (not a string
                        // handle), try to find its key by identity/equality or
                        // by a 'base' string stored inside the map form.
                        var compsScan = context.runtime().text2dComponents();
                        for (var e : compsScan.entrySet()) {
                            Object val = e.getValue();
                            if (val == handleObj || (val != null && val.equals(handleObj))) {
                                handle = e.getKey();
                                break;
                            }
                        }
                        // If still not found and handleObj looked like a map
                        // with a 'base' key, compare that base to component keys.
                        if (handle == null && handleObj instanceof java.util.Map<?,?> hm && hm.get("base") != null) {
                            String base = String.valueOf(hm.get("base"));
                            var compsScan2 = context.runtime().text2dComponents();
                            if (compsScan2.containsKey(base)) handle = base;
                        }
                    }
                    PjbClientMod.LOGGER.info("draw.2d.update: handleObj={} resolvedHandle={}", handleObj, handle);

                    if (handle != null) {
                        var comps = context.runtime().text2dComponents();
                        var existing = comps.get(handle);
                        PjbClientMod.LOGGER.info("draw.2d.update: existing component for handle {} = {}", handle, existing);
                        if (existing != null) {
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
                            return Map.of("status", "ok", "result", Map.of("updated", true));
                        }
                    }
                    return context.ok();
                } catch (Exception ex) {
                    return context.fail(ex.getMessage() == null ? "draw.2d.update failed" : ex.getMessage(), "CAPABILITY_EXECUTION_FAILED");
                }
            }

            Object result = method.invoke(context, args);
            if (result instanceof Map<?, ?> map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> typedMap = (Map<String, Object>) map;
                return typedMap;
            }
            return Map.of("status", "ok", "result", result);
        } catch (Exception ex) {
            return context.fail(ex.getMessage() == null ? "Capability execution failed" : ex.getMessage(),
                    "CAPABILITY_EXECUTION_FAILED");
        }
    }

    private static double toDouble(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(v)); } catch (Exception ignored) { return 0.0; }
    }
}
