package capabilities.draw2d_modules;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;
import com.pyjavabridge.client.runtime.ClientRuntime.ImageComponent2D;
import net.minecraft.util.Identifier;

import java.util.Map;

public final class image {
    private image() {
    }

    public static Object show(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();
        String handle = args.get("handle") == null ? null : String.valueOf(args.get("handle"));
        if (handle == null || handle.isBlank()) {
            handle = runtime.newHandle("draw2d.image");
        }

        Object image = args.get("image");
        double x = args.get("x") instanceof Number n ? n.doubleValue() : 0.0;
        double y = args.get("y") instanceof Number n ? n.doubleValue() : 0.0;
        if (args.get("pos") instanceof java.util.List<?> pos && pos.size() >= 2) {
            x = pos.get(0) instanceof Number n ? n.doubleValue() : x;
            y = pos.get(1) instanceof Number n ? n.doubleValue() : y;
        }
        double width = args.get("width") instanceof Number n ? n.doubleValue() : 64.0;
        double height = args.get("height") instanceof Number n ? n.doubleValue() : 64.0;
        try {
            Identifier texture = runtime.ensureTexture(handle, image);
            runtime.image2dComponents().put(handle, new ImageComponent2D(
                    texture,
                    x,
                    y,
                    Math.max(1.0, width),
                    Math.max(1.0, height)
            ));

            Object result = ClientRuntime.ok(Map.of("handle", handle));
            cacheHandle(context, result, image);
            return result;
        } catch (Exception ex) {
            return context.fail(ex.getMessage() == null ? "Failed to load image" : ex.getMessage(), "IMAGE_LOAD_FAILED");
        }
    }

    public static Object update(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();
        String handle = args.get("handle") == null ? "" : String.valueOf(args.get("handle"));
        if (handle.isBlank()) {
            return context.fail("Handle is required", "HANDLE_REQUIRED");
        }

        ImageComponent2D existing = runtime.image2dComponents().get(handle);
        if (existing == null && context.handles().get(handle) == null) {
            return context.fail("Handle not found: " + handle, "HANDLE_NOT_FOUND");
        }

        try {
            Object image = args.containsKey("image") ? args.get("image") : context.handles().get(handle);
            double x = args.get("x") instanceof Number n ? n.doubleValue() : (existing == null ? 0.0 : existing.x());
            double y = args.get("y") instanceof Number n ? n.doubleValue() : (existing == null ? 0.0 : existing.y());
            if (args.get("pos") instanceof java.util.List<?> pos && pos.size() >= 2) {
                x = pos.get(0) instanceof Number n ? n.doubleValue() : x;
                y = pos.get(1) instanceof Number n ? n.doubleValue() : y;
            }
            double width = args.get("width") instanceof Number n ? n.doubleValue() : (existing == null ? 64.0 : existing.width());
            double height = args.get("height") instanceof Number n ? n.doubleValue() : (existing == null ? 64.0 : existing.height());

            Identifier texture = runtime.ensureTexture(handle, image);
            runtime.image2dComponents().put(handle, new ImageComponent2D(
                    texture,
                    x,
                    y,
                    Math.max(1.0, width),
                    Math.max(1.0, height)
            ));

            Object result = ClientRuntime.ok(Map.of("handle", handle));
            cacheHandle(context, result, image);
            return result;
        } catch (Exception ex) {
            return context.fail(ex.getMessage() == null ? "Failed to update image" : ex.getMessage(), "IMAGE_UPDATE_FAILED");
        }
    }

    public static Object remove(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();
        String handle = args.get("handle") == null ? "" : String.valueOf(args.get("handle"));
        runtime.draw2dLines().remove(handle);
        runtime.draw2dRects().remove(handle);
        runtime.draw2dCircles().remove(handle);
        runtime.draw3dLines().remove(handle);
        runtime.draw3dRects().remove(handle);
        runtime.draw3dBalls().remove(handle);
        runtime.text2dComponents().remove(handle);
        runtime.text3dComponents().remove(handle);
        runtime.image2dComponents().remove(handle);
        runtime.image3dComponents().remove(handle);
        runtime.destroyTexture(handle);
        context.handles().remove(handle);
        return ClientRuntime.ok(Map.of("handle", handle));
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
}
