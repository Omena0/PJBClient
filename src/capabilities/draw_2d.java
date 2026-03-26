package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.Map;

public final class draw_2d {
    private draw_2d() {
    }

    public static Object line(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();
        String handle = asHandle(args.get("handle"));
        if (handle == null) {
            handle = runtime.newHandle("draw2d.line");
        }

        runtime.draw2dLines().put(handle, new ClientRuntime.Line2D(
                asDouble(args.get("x")),
                asDouble(args.get("y")),
                asDouble(args.get("x2")),
                asDouble(args.get("y2")),
                Math.max(1.0, args.get("width") instanceof Number n ? n.doubleValue() : 1.0),
                asColor(args.get("color"), 0xFFFFFFFF)
        ));

        return ClientRuntime.ok(Map.of("handle", handle));
    }

    public static Object rect(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();
        String handle = asHandle(args.get("handle"));
        if (handle == null) {
            handle = runtime.newHandle("draw2d.rect");
        }

        runtime.draw2dRects().put(handle, new ClientRuntime.Rect2D(
                asDouble(args.get("x")),
                asDouble(args.get("y")),
                asDouble(args.get("x2")),
                asDouble(args.get("y2")),
                Math.max(0.0, args.get("width") instanceof Number n ? n.doubleValue() : 0.0),
                Math.max(0.0, args.get("corner_radius") instanceof Number n ? n.doubleValue() : 0.0),
                asColor(args.get("color"), 0xFFFFFFFF)
        ));

        return ClientRuntime.ok(Map.of("handle", handle));
    }

    public static Object circle(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();
        String handle = asHandle(args.get("handle"));
        if (handle == null) {
            handle = runtime.newHandle("draw2d.circle");
        }

        runtime.draw2dCircles().put(handle, new ClientRuntime.Circle2D(
                asDouble(args.get("x")),
                asDouble(args.get("y")),
                Math.max(0.0, asDouble(args.get("radius"))),
                asColor(args.get("color"), 0xFFFFFFFF)
        ));

        return ClientRuntime.ok(Map.of("handle", handle));
    }

    private static String asHandle(Object value) {
        if (value == null) {
            return null;
        }
        String handle = String.valueOf(value);
        return handle.isBlank() ? null : handle;
    }

    private static double asDouble(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null) {
            return 0.0;
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (Exception ignored) {
            return 0.0;
        }
    }

    private static int asColor(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (!(value instanceof String text)) {
            return fallback;
        }

        String normalized = text.trim();
        if (normalized.startsWith("#")) {
            normalized = normalized.substring(1);
        }
        if (normalized.startsWith("0x") || normalized.startsWith("0X")) {
            normalized = normalized.substring(2);
        }

        try {
            long parsed = Long.parseLong(normalized, 16);
            if (normalized.length() <= 6) {
                parsed |= 0xFF000000L;
            }
            return (int) parsed;
        } catch (Exception ignored) {
            return fallback;
        }
    }
}
