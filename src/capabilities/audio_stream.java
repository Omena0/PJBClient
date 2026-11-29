package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.Map;

public final class audio_stream {
    private audio_stream() {}

    public static Object start(CommandContext context, Map<String, Object> args) {
        String sid = args.get("stream_id") == null ? context.runtime().newHandle("astream") : String.valueOf(args.get("stream_id"));
        int sampleRate = args.get("sample_rate") instanceof Number n ? ((Number) args.get("sample_rate")).intValue() : 48000;
        int channels = args.get("channels") instanceof Number n2 ? ((Number) args.get("channels")).intValue() : 2;

        boolean ok = context.runtime().startAudioStream(sid, sampleRate, channels);
        if (!ok) return context.fail("Failed to start audio stream", "STREAM_START_FAILED");
        return ClientRuntime.ok(Map.of("stream_id", sid));
    }

    public static Object stop(CommandContext context, Map<String, Object> args) {
        String sid = args.get("stream_id") == null ? "" : String.valueOf(args.get("stream_id"));
        boolean ok = context.runtime().stopAudioStream(sid);
        return ClientRuntime.ok(Map.of("stopped", ok));
    }

    public static Object set_volume(CommandContext context, Map<String, Object> args) {
        String sid = args.get("stream_id") == null ? "" : String.valueOf(args.get("stream_id"));
        float vol = args.get("volume") instanceof Number n ? ((Number) n).floatValue() : 1.0f;
        boolean ok = context.runtime().setAudioStreamVolume(sid, vol);
        return ClientRuntime.ok(Map.of("stream_id", sid, "volume", vol, "applied", ok));
    }

    public static Object pause(CommandContext context, Map<String, Object> args) {
        String sid = args.get("stream_id") == null ? "" : String.valueOf(args.get("stream_id"));
        boolean ok = context.runtime().pauseAudioStream(sid);
        return ClientRuntime.ok(Map.of("stream_id", sid, "paused", ok));
    }

    public static Object resume(CommandContext context, Map<String, Object> args) {
        String sid = args.get("stream_id") == null ? "" : String.valueOf(args.get("stream_id"));
        boolean ok = context.runtime().resumeAudioStream(sid);
        return ClientRuntime.ok(Map.of("stream_id", sid, "resumed", ok));
    }
}
