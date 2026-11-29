package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.LinkedHashMap;
import java.util.Map;

public final class animate {
    private animate() {}

    public static Object start(CommandContext context, Map<String, Object> args) {
        ClientRuntime rt = context.runtime();
        String target = String.valueOf(args.getOrDefault("target", args.getOrDefault("handle", "")));
        String property = String.valueOf(args.getOrDefault("property", ""));
        long duration = (long) Math.max(0L, (long) asDouble(args.getOrDefault("duration_ms", args.getOrDefault("duration", 0))));
        double to = asDouble(args.getOrDefault("to", 0));
        double from;
        if (args.containsKey("from")) {
            from = asDouble(args.get("from"));
        } else {
            from = rt.getNumericProperty(target, property, to);
        }
        boolean loop = asBoolean(args.getOrDefault("loop", false));
        boolean pingpong = asBoolean(args.getOrDefault("pingpong", false));
        String easing = String.valueOf(args.getOrDefault("easing", "linear"));

        if (target == null || target.isBlank() || property == null || property.isBlank()) {
            return ClientRuntime.fail("missing target or property", "invalid_args");
        }

        String id = rt.startAnimation(target, property, from, to, duration, easing, loop, pingpong);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("animation_id", id);
        return ClientRuntime.ok(out);
    }

    public static Object stop(CommandContext context, Map<String, Object> args) {
        String id = String.valueOf(args.getOrDefault("animation_id", args.getOrDefault("id", "")));
        if (id == null || id.isBlank()) {
            return ClientRuntime.fail("missing id", "invalid_args");
        }
        boolean ok = context.runtime().stopAnimation(id);
        if (!ok) return ClientRuntime.fail("animation not found", "not_found");
        return ClientRuntime.ok(Map.of("id", id));
    }

    private static double asDouble(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(v)); } catch (Exception ignored) { return 0.0; }
    }

    private static boolean asBoolean(Object v) {
        if (v instanceof Boolean b) return b;
        if (v == null) return false;
        return "true".equalsIgnoreCase(String.valueOf(v));
    }
}
