package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.Map;

public final class voice {
    private voice() {}

    public static Object subscribe(CommandContext context, Map<String, Object> args) {
        String sid = args.get("stream_id") == null ? "" : String.valueOf(args.get("stream_id"));
        String source = args.get("source_player") == null ? "" : String.valueOf(args.get("source_player"));
        boolean mix = args.get("mix") instanceof Boolean b ? b : false;
        return ClientRuntime.ok(Map.of("subscribed", true, "stream_id", sid, "source", source));
    }

    public static Object unsubscribe(CommandContext context, Map<String, Object> args) {
        String sid = args.get("stream_id") == null ? "" : String.valueOf(args.get("stream_id"));
        return ClientRuntime.ok(Map.of("unsubscribed", true, "stream_id", sid));
    }
}
