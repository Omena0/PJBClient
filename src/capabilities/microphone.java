package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.Map;

public final class microphone {
    private microphone() { }

    public static Object start(CommandContext context, Map<String, Object> args) {
        String sid = args.get("stream_id") == null ? context.runtime().newHandle("mic")
                : String.valueOf(args.get("stream_id"));

        return ClientRuntime.ok(Map.of("stream_id", sid));
    }

    public static Object stop(CommandContext context, Map<String, Object> args) {
        String sid = args.get("stream_id") == null ? "" : String.valueOf(args.get("stream_id"));
        return ClientRuntime.ok(Map.of("stopped", true));
    }

    public static Object set_mute(CommandContext context, Map<String, Object> args) {
        boolean muted = false;
        if (args.get("muted") instanceof Boolean b)
            muted = b;

        return ClientRuntime.ok(Map.of("muted", muted));
    }

    public static Object get_state(CommandContext context, Map<String, Object> args) {
        return ClientRuntime.ok(Map.of("state", "idle"));
    }

    public static Object level_subscribe(CommandContext context, Map<String, Object> args) {
        String sid = args.get("stream_id") == null ? "" : String.valueOf(args.get("stream_id"));
        return ClientRuntime.ok(Map.of("subscribed", true, "stream_id", sid));
    }

    public static Object level_unsubscribe(CommandContext context, Map<String, Object> args) {
        String sid = args.get("stream_id") == null ? "" : String.valueOf(args.get("stream_id"));
        return ClientRuntime.ok(Map.of("unsubscribed", true, "stream_id", sid));
    }

    public static Object vad_set(CommandContext context, Map<String, Object> args) {
        boolean enabled = args.get("enabled") instanceof Boolean b && b;
        return ClientRuntime.ok(Map.of("enabled", enabled));
    }
}
