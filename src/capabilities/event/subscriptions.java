package capabilities.event;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.Map;

public final class subscriptions {
    private subscriptions() {
    }

    public static Object on(CommandContext context, Map<String, Object> args) {
        String event = args.get("event") == null ? "" : String.valueOf(args.get("event"));
        return switch (event) {
            case "keydown" -> capabilities.events.keydown(context, args);
            case "keyup" -> capabilities.events.keyup(context, args);
            case "keybind" -> capabilities.events.keybind(context, args);
            case "network.custom_recv" -> capabilities.events_modules.network.custom_recv(context,
                    Map.of("subscribe", true));
            case "mouse_move" -> capabilities.events.mousemove(context, args);
            case "mouse_button" -> capabilities.events.mousebutton(context, args);
            default -> context.fail("Unsupported event subscription: " + event, "EVENT_UNSUPPORTED");
        };
    }

    public static Object off(CommandContext context, Map<String, Object> args) {
        ClientRuntime runtime = context.runtime();
        String event = args.get("event") == null ? "" : String.valueOf(args.get("event"));
        return switch (event) {
            case "keydown" -> {
                int code = ClientRuntime.parseKeyCode(String.valueOf(args.getOrDefault("key", "")));
                if (code < 0) {
                    yield context.fail("Invalid key", "INVALID_KEY");
                }
                runtime.keydownKeys().remove(code);
                runtime.lastKeyStates().remove(code);
                yield ClientRuntime.ok(Map.of("event", event, "key_code", code, "subscribed", false));
            }
            case "keyup" -> {
                int code = ClientRuntime.parseKeyCode(String.valueOf(args.getOrDefault("key", "")));
                if (code < 0) {
                    yield context.fail("Invalid key", "INVALID_KEY");
                }
                runtime.keyupKeys().remove(code);
                runtime.lastKeyStates().remove(code);
                yield ClientRuntime.ok(Map.of("event", event, "key_code", code, "subscribed", false));
            }
            case "keybind" -> {
                String bind = String.valueOf(args.getOrDefault("bind", ""));
                if (bind.isBlank()) {
                    yield context.fail("bind is required", "INVALID_BIND");
                }
                runtime.keybindSubscriptions().remove(bind);
                yield ClientRuntime.ok(Map.of("event", event, "bind", bind, "subscribed", false));
            }
            case "network.custom_recv" -> {
                runtime.setNetworkCustomRecvSubscribed(false);
                yield ClientRuntime.ok(Map.of("event", event, "subscribed", false));
            }
            case "mouse_move" -> {
                runtime.setMouseMoveSubscribed(false);
                yield ClientRuntime.ok(Map.of("event", event, "subscribed", false));
            }
            case "mouse_button" -> {
                Object b = args.getOrDefault("button", "left");
                String buttonStr = b == null ? "left" : String.valueOf(b);
                int buttonCode = switch (buttonStr.toLowerCase()) {
                    case "left" -> org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_1;
                    case "right" -> org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_2;
                    case "middle" -> org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_3;
                    default -> {
                        int bc = -1;
                        try { bc = Integer.parseInt(buttonStr); } catch (Exception ignored) {}
                        yield bc < 0 ? org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_1 : bc;
                    }
                };
                try { runtime.mouseButtonSubscriptions().remove(buttonCode); } catch (Exception ignored) {}
                yield ClientRuntime.ok(Map.of("event", event, "button", buttonCode, "subscribed", false));
            }
            default -> context.fail("Unsupported event unsubscription: " + event, "EVENT_UNSUPPORTED");
        };
    }
}
