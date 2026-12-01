package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Voice playback. The server relays a speaker's microphone chunks to subscribers as
 * audio_stream_chunk data; this capability opens the local stream those chunks play on.
 */
public final class voice {
    private voice() {}

    public static Object subscribe(CommandContext context, Map<String, Object> args) {
        String source = text(args, "source_player");
        if (source.isBlank()) {
            return ClientRuntime.fail("source_player is required", "INVALID_ARGUMENT");
        }
        String sid = text(args, "stream_id");
        if (sid.isBlank()) {
            sid = "voice:" + source;
        }
        Map<String, Object> startArgs = new LinkedHashMap<>();
        startArgs.put("stream_id", sid);
        startArgs.put("sample_rate", args.get("sample_rate") instanceof Number n ? n.intValue() : 16000);
        startArgs.put("channels", args.get("channels") instanceof Number c ? c.intValue() : 1);
        Object started = audio_stream.start(context, startArgs);
        if (started instanceof Map<?, ?> map && "ok".equals(map.get("status"))) {
            return ClientRuntime.ok(Map.of("subscribed", true, "stream_id", sid, "source_player", source));
        }
        return started;
    }

    public static Object unsubscribe(CommandContext context, Map<String, Object> args) {
        String source = text(args, "source_player");
        String sid = text(args, "stream_id");
        if (sid.isBlank() && !source.isBlank()) {
            sid = "voice:" + source;
        }
        if (sid.isBlank()) {
            return ClientRuntime.fail("stream_id or source_player is required", "INVALID_ARGUMENT");
        }
        return audio_stream.stop(context, Map.of("stream_id", sid));
    }

    private static String text(Map<String, Object> args, String key) {
        return args.get(key) == null ? "" : String.valueOf(args.get(key));
    }
}
