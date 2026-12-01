package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.Map;

public final class microphone {
    private microphone() { }

    public static Object start(CommandContext context, Map<String, Object> args) {
        String sid = args.get("stream_id") == null ? context.runtime().newHandle("mic")
                : String.valueOf(args.get("stream_id"));
        int sampleRate = intArg(args, "sample_rate", 16000);
        int channels = intArg(args, "channels", 1);
        int chunkSize = intArg(args, "chunk_size", 4096);
        if (!context.runtime().mic().startMicrophone(sid, sampleRate, channels, chunkSize)) {
            return ClientRuntime.fail("microphone could not start: no input device, or stream already running", "MIC_START_FAILED");
        }
        return ClientRuntime.ok(Map.of("stream_id", sid, "sample_rate", sampleRate, "channels", channels));
    }

    public static Object stop(CommandContext context, Map<String, Object> args) {
        String sid = streamId(args);
        if (!context.runtime().mic().stopMicrophone(sid)) {
            return ClientRuntime.fail("no microphone stream with id " + sid, "MIC_NOT_RUNNING");
        }
        return ClientRuntime.ok(Map.of("stopped", true, "stream_id", sid));
    }

    public static Object set_mute(CommandContext context, Map<String, Object> args) {
        boolean muted = args.get("muted") instanceof Boolean b ? b : true;
        context.runtime().mic().setMicrophoneMuted(muted);
        return ClientRuntime.ok(Map.of("muted", muted));
    }

    public static Object get_state(CommandContext context, Map<String, Object> args) {
        return ClientRuntime.ok(context.runtime().mic().getMicrophoneState());
    }

    public static Object level_subscribe(CommandContext context, Map<String, Object> args) {
        String sid = streamId(args);
        int interval = intArg(args, "interval_ms", 250);
        if (!context.runtime().mic().subscribeMicrophoneLevel(sid, interval)) {
            return ClientRuntime.fail("stream_id is required", "INVALID_ARGUMENT");
        }
        return ClientRuntime.ok(Map.of("subscribed", true, "stream_id", sid, "interval_ms", Math.max(10, interval)));
    }

    public static Object level_unsubscribe(CommandContext context, Map<String, Object> args) {
        String sid = streamId(args);
        if (!context.runtime().mic().unsubscribeMicrophoneLevel(sid)) {
            return ClientRuntime.fail("no level subscription for " + sid, "MIC_NOT_SUBSCRIBED");
        }
        return ClientRuntime.ok(Map.of("unsubscribed", true, "stream_id", sid));
    }

    public static Object vad_set(CommandContext context, Map<String, Object> args) {
        boolean enabled = args.get("enabled") instanceof Boolean b && b;
        double threshold = args.get("threshold") instanceof Number n ? n.doubleValue() : 0.02;
        int minSpeechMs = intArg(args, "min_speech_ms", 200);
        context.runtime().mic().setVadConfig(enabled, threshold, minSpeechMs);
        return ClientRuntime.ok(Map.of(
                "enabled", enabled,
                "threshold", context.runtime().mic().vadThreshold(),
                "min_speech_ms", context.runtime().mic().vadMinSpeechMs()));
    }

    private static String streamId(Map<String, Object> args) {
        return args.get("stream_id") == null ? "" : String.valueOf(args.get("stream_id"));
    }

    private static int intArg(Map<String, Object> args, String key, int fallback) {
        return args.get(key) instanceof Number n ? n.intValue() : fallback;
    }
}
