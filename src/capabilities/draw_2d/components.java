package capabilities.draw2d_modules;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;

import java.util.Map;

public final class components {
    private components() {
    }

    public static Object text(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();
        String handle = args.get("handle") == null ? null : String.valueOf(args.get("handle"));
        if (handle == null || handle.isBlank()) {
            handle = runtime.newHandle("draw2d.text");
        }
        final String h = handle;

        String text = args.get("text") == null ? "" : String.valueOf(args.get("text"));
        double x = args.get("x") instanceof Number n ? n.doubleValue() : 0.0;
        double y = args.get("y") instanceof Number n ? n.doubleValue() : 0.0;
        Object posObj = args.get("pos");
        if (posObj instanceof java.util.List<?> pos && pos.size() >= 2) {
            x = pos.get(0) instanceof Number n ? n.doubleValue() : x;
            y = pos.get(1) instanceof Number n ? n.doubleValue() : y;
        } else if (posObj instanceof java.util.Map<?,?> pm) {
            Object px = pm.get("x");
            Object py = pm.get("y");
            if (px instanceof Number n2) x = n2.doubleValue(); else if (px != null) try { x = Double.parseDouble(String.valueOf(px)); } catch (Exception ignored) {}
            if (py instanceof Number n3) y = n3.doubleValue(); else if (py != null) try { y = Double.parseDouble(String.valueOf(py)); } catch (Exception ignored) {}
        }
        double fontSize = args.get("font_size") instanceof Number n ? n.doubleValue() : 9.0;
        int color = asColor(args.get("color"), 0xFFFFFFFF);

        runtime.text2dComponents().put(handle, new ClientRuntime.TextComponent2D(
            text,
            x,
            y,
            Math.max(1.0, fontSize),
            color
        ));

        // Build a result map that includes the handle and method proxies so
        // client scripts can call `text.update(...)` and `text.remove()` on
        // the returned object.
        Map<String, Object> inner = new java.util.LinkedHashMap<>();
        inner.put("__class__", "draw.2d");
        inner.put("handle", handle);

        // Compute screen-space width/height (0..1). Use the client's
        // text renderer and current window size. Font scaling mirrors the
        // renderer: scale = fontSize / 9.0
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null && mc.getWindow() != null && mc.textRenderer != null) {
                TextRenderer tr = mc.textRenderer;
                float scale = (float) (Math.max(1.0, fontSize) / 9.0);
                int pixelW = tr.getWidth(text);
                int pixelH = tr.fontHeight;
                // Use scaled window dimensions so normalized sizes match
                // the DrawContext / renderer coordinate space.
                int winW = mc.getWindow().getScaledWidth();
                int winH = mc.getWindow().getScaledHeight();
                double normW = winW <= 0 ? 0.0 : (pixelW * scale) / (double) winW;
                double normH = winH <= 0 ? 0.0 : (pixelH * scale) / (double) winH;
                inner.put("width", normW);
                inner.put("height", normH);
            } else {
                inner.put("width", 0.0);
                inner.put("height", 0.0);
            }
        } catch (Throwable ignored) {
            inner.put("width", 0.0);
            inner.put("height", 0.0);
        }

        // update proxy: accepts kwargs (interpreter will pass kwargs as last arg)
        inner.put("update", (java.util.function.Function<Object[], Object>) (callArgs) -> {
            Map<String, Object> callKw = new java.util.LinkedHashMap<>();
            if (callArgs != null && callArgs.length > 0 && callArgs[callArgs.length - 1] instanceof Map<?, ?>) {
                @SuppressWarnings("unchecked")
                Map<String, Object> provided = (Map<String, Object>) callArgs[callArgs.length - 1];
                callKw.putAll(provided);
            }
            callKw.putIfAbsent("handle", h);
            return update(context, callKw);
        });

        inner.put("remove", (java.util.function.Function<Object[], Object>) (callArgs) -> {
            Map<String, Object> callKw = new java.util.LinkedHashMap<>();
            if (callArgs != null && callArgs.length > 0 && callArgs[callArgs.length - 1] instanceof Map<?, ?>) {
                @SuppressWarnings("unchecked")
                Map<String, Object> provided = (Map<String, Object>) callArgs[callArgs.length - 1];
                callKw.putAll(provided);
            }
            callKw.putIfAbsent("handle", h);
            return remove(context, callKw);
        });

        Object result = ClientRuntime.ok(inner);
        // Cache the visible value for handle lookups
        cacheHandle(context, result, text);
        return result;
    }

    public static Object update(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();
        String handle = args.get("handle") == null ? "" : String.valueOf(args.get("handle"));
        if (handle.isBlank()) {
            return context.fail("Missing handle", "HANDLE_REQUIRED");
        }

        ClientRuntime.TextComponent2D old2d = runtime.text2dComponents().get(handle);
            if (old2d != null) {
                double newX = old2d.x();
                double newY = old2d.y();
                Object pos = args.get("pos");
                if (pos instanceof java.util.Map<?,?> ppm) {
                    Object px = ppm.get("x");
                    Object py = ppm.get("y");
                    if (px instanceof Number n2) newX = n2.doubleValue(); else if (px != null) try { newX = Double.parseDouble(String.valueOf(px)); } catch (Exception ignored) {}
                    if (py instanceof Number n3) newY = n3.doubleValue(); else if (py != null) try { newY = Double.parseDouble(String.valueOf(py)); } catch (Exception ignored) {}
                } else if (pos instanceof java.util.List<?> pl && pl.size() >= 2) {
                    if (pl.get(0) instanceof Number n2) newX = n2.doubleValue(); else if (pl.get(0) != null) try { newX = Double.parseDouble(String.valueOf(pl.get(0))); } catch (Exception ignored) {}
                    if (pl.get(1) instanceof Number n3) newY = n3.doubleValue(); else if (pl.get(1) != null) try { newY = Double.parseDouble(String.valueOf(pl.get(1))); } catch (Exception ignored) {}
                }

                // honor explicit x/y keys if provided
                if (args.get("x") instanceof Number nx) newX = nx.doubleValue(); else if (args.get("x") != null) try { newX = Double.parseDouble(String.valueOf(args.get("x"))); } catch (Exception ignored) {}
                if (args.get("y") instanceof Number ny) newY = ny.doubleValue(); else if (args.get("y") != null) try { newY = Double.parseDouble(String.valueOf(args.get("y"))); } catch (Exception ignored) {}

                String newText = stringArg(args, "text", old2d.text());
                double newFont = Math.max(1.0, doubleArg(args, "font_size", old2d.fontSize()));
                runtime.text2dComponents().put(handle, new ClientRuntime.TextComponent2D(
                        newText,
                        newX,
                        newY,
                        newFont,
                        asColor(args.get("color"), old2d.color())
                ));

                // Recompute normalized width/height as above
                try {
                    MinecraftClient mc = MinecraftClient.getInstance();
                    if (mc != null && mc.getWindow() != null && mc.textRenderer != null) {
                        TextRenderer tr = mc.textRenderer;
                        float scale = (float) (newFont / 9.0);
                        int pixelW = tr.getWidth(newText);
                        int pixelH = tr.fontHeight;
                        // Match renderer's scaled UI coordinates here as well.
                        int winW = mc.getWindow().getScaledWidth();
                        int winH = mc.getWindow().getScaledHeight();
                        double normW = winW <= 0 ? 0.0 : (pixelW * scale) / (double) winW;
                        double normH = winH <= 0 ? 0.0 : (pixelH * scale) / (double) winH;
                        return ClientRuntime.ok(Map.of("handle", handle, "width", normW, "height", normH));
                    }
                } catch (Throwable ignored) {}

                return ClientRuntime.ok(Map.of("handle", handle));
            }

        ClientRuntime.TextComponent3D old3d = runtime.text3dComponents().get(handle);
        if (old3d != null) {
            runtime.text3dComponents().put(handle, new ClientRuntime.TextComponent3D(
                    stringArg(args, "text", old3d.text()),
                    doubleArg(args, "x", old3d.x()),
                    doubleArg(args, "y", old3d.y()),
                    doubleArg(args, "z", old3d.z()),
                    Math.max(1.0, doubleArg(args, "font_size", old3d.fontSize())),
                    doubleArg(args, "yaw", old3d.yaw()),
                    doubleArg(args, "pitch", old3d.pitch()),
                    asColor(args.get("color"), old3d.color())
            ));
            return ClientRuntime.ok(Map.of("handle", handle));
        }

        return context.fail("Handle not found: " + handle, "HANDLE_NOT_FOUND");
    }

    public static Object remove(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();
        String handle = args.get("handle") == null ? "" : String.valueOf(args.get("handle"));
        if (handle.isBlank()) {
            return context.fail("Missing handle", "HANDLE_REQUIRED");
        }

        context.handles().remove(handle);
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
        return ClientRuntime.ok(Map.of("handle", handle));
    }

    private static double doubleArg(Map<String, Object> args, String key, double fallback) {
        Object value = args.get(key);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null) {
            return fallback;
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static String stringArg(Map<String, Object> args, String key, String fallback) {
        Object value = args.get(key);
        return value == null ? fallback : String.valueOf(value);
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

    @SuppressWarnings("unchecked")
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
