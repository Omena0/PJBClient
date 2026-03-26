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
}
