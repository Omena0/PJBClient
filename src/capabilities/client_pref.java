package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class client_pref {
    private static final Map<String, Object> prefs = new ConcurrentHashMap<>();
    private client_pref() {}

    public static Object set(CommandContext context, Map<String, Object> args) {
        String key = args.get("key") == null ? "" : String.valueOf(args.get("key"));
        Object value = args.get("value");
        if (value == null) {
            prefs.remove(key);
        } else {
            prefs.put(key, value);
        }
        return ClientRuntime.ok(Map.of("ok", true, "key", key));
    }

    public static Object get(CommandContext context, Map<String, Object> args) {
        String key = args.get("key") == null ? "" : String.valueOf(args.get("key"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("key", key);
        result.put("value", prefs.get(key));
        return ClientRuntime.ok(result);
    }
}
