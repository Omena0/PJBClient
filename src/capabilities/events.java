package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.Map;

public final class events {
    private events() {
    }

    public static Object keydown(CommandContext context, Map<String, Object> args) {
        String key = args.get("key") == null ? "" : String.valueOf(args.get("key"));

        int code = ClientRuntime.parseKeyCode(key);
        if (code < 0) {
            return context.fail("Invalid key: " + key, "INVALID_KEY");
        }

        context.runtime().keydownKeys().add(code);
        return ClientRuntime.ok(Map.of("key", key, "key_code", code));
    }

    public static Object keyup(CommandContext context, Map<String, Object> args) {
        String key = args.get("key") == null ? "" : String.valueOf(args.get("key"));

        int code = ClientRuntime.parseKeyCode(key);
        if (code < 0) {
            return context.fail("Invalid key: " + key, "INVALID_KEY");
        }

        context.runtime().keyupKeys().add(code);
        return ClientRuntime.ok(Map.of("key", key, "key_code", code));
    }

    public static Object keybind(CommandContext context, Map<String, Object> args) {
        String bind = args.get("bind") == null ? "" : String.valueOf(args.get("bind"));

        if (bind.isBlank()) {
            return context.fail("bind is required", "INVALID_BIND");
        }

        context.runtime().keybindSubscriptions().add(bind);
        return ClientRuntime.ok(Map.of("bind", bind));
    }

    public static Object mousemove(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();

        boolean subscribe = args.getOrDefault("subscribe", true) instanceof Boolean b ? b
                : Boolean.parseBoolean(String.valueOf(args.getOrDefault("subscribe", "true")));

        long throttle = 0L;

        Object tm = args.get("throttle_ms");
        if (tm instanceof Number n)
            throttle = n.longValue();

        else
            try {
                throttle = Long.parseLong(String.valueOf(tm));
            } catch (Exception ignored) { }

        runtime.setMouseMoveSubscribed(subscribe);
        runtime.setMouseMoveThrottleMs(Math.max(0L, throttle));

        return ClientRuntime.ok(
                Map.of("event", "mouse_move", "subscribed",
                       subscribe,
                       "throttle_ms",
                       runtime.mouseMoveThrottleMs()
                    )
                );
    }

    public static Object mousebutton(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();

        String buttonStr = args.getOrDefault("button", "left") == null ? "left"
                : String.valueOf(args.getOrDefault("button", "left"));

        boolean subscribe = args.getOrDefault("subscribe", true) instanceof Boolean b ? b
                : Boolean.parseBoolean(String.valueOf(args.getOrDefault("subscribe", "true")));

        int buttonCode = switch (buttonStr.toLowerCase()) {
            case "left" -> org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_1;
            case "right" -> org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_2;
            case "middle" -> org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_3;

            default -> {
                int bc = -1;
                try {
                    bc = Integer.parseInt(buttonStr);
                } catch (Exception ignored) { }

                yield bc < 0 ? org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_1 : bc;
            }
        };

        return ClientRuntime.ok(Map.of("event", "mouse_button", "button", buttonCode, "subscribed", subscribe));
    }
}
