package capabilities.draw3d_modules;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;
import net.minecraft.util.Identifier;

import java.util.Map;

public final class components {
    private components() {
    }

    public static Object text(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();
        String handle = args.get("handle") == null ? null : String.valueOf(args.get("handle"));
        if (handle == null || handle.isBlank()) {
            handle = runtime.newHandle("draw3d.text");
        }

        String text = args.get("text") == null ? "" : String.valueOf(args.get("text"));
        double x = asDouble(args.get("x"));
        double y = asDouble(args.get("y"));
        double z = asDouble(args.get("z"));
        double fontSize = args.get("font_size") instanceof Number n ? n.doubleValue() : 9.0;
        double yaw = args.get("yaw") instanceof Number n ? n.doubleValue() : 0.0;
        double pitch = args.get("pitch") instanceof Number n ? n.doubleValue() : 0.0;
        int color = asColor(args.get("color"), 0xFFFFFFFF);

        runtime.text3dComponents().put(handle, new ClientRuntime.TextComponent3D(
            text,
            x,
            y,
            z,
            Math.max(1.0, fontSize),
            yaw,
            pitch,
            color
        ));

        Object result = ClientRuntime.ok(Map.of("handle", handle));
        cacheHandle(context, result, text);
        return result;
    }

    public static Object image(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();
        String handle = args.get("handle") == null ? null : String.valueOf(args.get("handle"));
        if (handle == null || handle.isBlank()) {
            handle = runtime.newHandle("draw3d.image");
        }

        Object image = args.get("image");
        double x = asDouble(args.get("x"));
        double y = asDouble(args.get("y"));
        double z = asDouble(args.get("z"));
        double width = args.get("width") instanceof Number n ? n.doubleValue() : 64.0;
        double height = args.get("height") instanceof Number n ? n.doubleValue() : 64.0;
        double yaw = args.get("yaw") instanceof Number n ? n.doubleValue() : 0.0;
        double pitch = args.get("pitch") instanceof Number n ? n.doubleValue() : 0.0;

        try {
            Identifier texture = runtime.ensureTexture(handle, image);
            runtime.image3dComponents().put(handle, new ClientRuntime.ImageComponent3D(
                    texture,
                    x,
                    y,
                    z,
                    Math.max(1.0, width),
                    Math.max(1.0, height),
                    yaw,
                    pitch
            ));

            Object result = ClientRuntime.ok(Map.of("handle", handle));
            cacheHandle(context, result, image);
            return result;
        } catch (Exception ex) {
            return context.fail(ex.getMessage() == null ? "Failed to load 3D image" : ex.getMessage(), "IMAGE_LOAD_FAILED");
        }
    }

    private static void cacheHandle(CommandContext context, Object result, Object value) {
        if (!(result instanceof Map<?, ?> map)) {
            return;
        }
        Object resultObj = map.get("result");
        if (!(resultObj instanceof Map<?, ?> nested)) {
            return;
        }
        Object handleObj = nested.get("handle");
        if (handleObj == null) {
            return;
        }
        String handle = String.valueOf(handleObj);
        if (!handle.isBlank()) {
            context.handles().put(handle, value);
        }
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
