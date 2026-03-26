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
            default -> context.fail("Unsupported event unsubscription: " + event, "EVENT_UNSUPPORTED");
        };
    }
}
